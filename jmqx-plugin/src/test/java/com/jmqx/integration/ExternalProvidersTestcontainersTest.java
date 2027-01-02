/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jmqx.integration;

import com.jmqx.acl.AclAction;
import com.jmqx.acl.AclDecision;
import com.jmqx.acl.AclRequest;
import com.jmqx.acl.RedisAclAuthorizer;
import com.jmqx.auth.AuthProperties;
import com.jmqx.auth.AuthRequest;
import com.jmqx.auth.JdbcAuthProvider;
import com.jmqx.auth.PasswordHashes;
import com.jmqx.auth.RedisAuthProvider;
import com.jmqx.bridge.BridgeMessage;
import com.jmqx.bridge.BridgeProperties;
import com.jmqx.bridge.KafkaMessageBridge;
import com.jmqx.protocol.AuthDecision;
import com.jmqx.redis.LettuceRedisClient;
import com.jmqx.rule.RuleActionEvent;
import com.jmqx.rule.sink.JdbcBatchedRuleSink;
import com.jmqx.rule.sink.KafkaBatchedRuleSink;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Live external integration tests backed by real Redis, PostgreSQL, and Apache Kafka containers.
 * Automatically skipped when no Docker daemon is available; enforced in CI.
 */
@Tag("testcontainers")
@Testcontainers(disabledWithoutDocker = true)
class ExternalProvidersTestcontainersTest {

    @Container
    static final GenericContainer<?> REDIS =
        new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
        new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @Container
    static final KafkaContainer KAFKA =
        new KafkaContainer(DockerImageName.parse("apache/kafka-native:3.8.0"));

    @Test
    void shouldAuthenticateAndAuthorizeAgainstRealRedisContainer() {
        String host = REDIS.getHost();
        int port = REDIS.getMappedPort(6379);

        String pbkdf2Hash = PasswordHashes.pbkdf2StorageFormat("s3cr3t-pbkdf2", "salt-redis", 10_000);
        String bcryptHash = BCrypt.hashpw("s3cr3t-bcrypt", BCrypt.gensalt(4));

        try (RedisClient adminClient = RedisClient.create("redis://" + host + ":" + port);
             StatefulRedisConnection<String, String> conn = adminClient.connect()) {
            RedisCommands<String, String> commands = conn.sync();
            commands.set("auth:alice", pbkdf2Hash);
            commands.set("auth:bob", bcryptHash);
            commands.set("acl:publish:alice:sensors/temp", "allow");
            commands.set("acl:subscribe:alice:admin/#", "deny");
        }

        LettuceRedisClient authRedis = new LettuceRedisClient(host, port, "", 0, 3000);
        LettuceRedisClient aclRedis = new LettuceRedisClient(host, port, "", 0, 3000);
        RedisAuthProvider authProvider = new RedisAuthProvider("auth", authRedis);
        RedisAclAuthorizer aclAuthorizer = new RedisAclAuthorizer("acl", aclRedis);
        try {
            assertEquals(AuthDecision.ALLOW,
                authProvider.authenticateResult(new AuthRequest("c1", "alice", "s3cr3t-pbkdf2")).decision());
            assertEquals(AuthDecision.ALLOW,
                authProvider.authenticateAsync(new AuthRequest("c2", "bob", "s3cr3t-bcrypt")).join().decision());
            assertEquals(AuthDecision.DENY,
                authProvider.authenticateResult(new AuthRequest("c1", "alice", "wrong-pass")).decision());
            assertEquals(AuthDecision.NOT_FOUND,
                authProvider.authenticateAsync(new AuthRequest("c3", "unknown", "pass")).join().decision());

            assertEquals(AclDecision.ALLOW,
                aclAuthorizer.authorize(new AclRequest("c1", "alice", "sensors/temp", AclAction.PUBLISH)));
            assertEquals(AclDecision.DENY,
                aclAuthorizer.authorizeAsync(new AclRequest("c1", "alice", "admin/#", AclAction.SUBSCRIBE)).join());
            assertEquals(AclDecision.NOT_FOUND,
                aclAuthorizer.authorize(new AclRequest("c2", "bob", "other/topic", AclAction.SUBSCRIBE)));
        } finally {
            authProvider.close();
            aclAuthorizer.close();
        }
    }

    @Test
    void shouldAuthenticateAndBatchWriteRulesAgainstRealPostgresContainer() throws Exception {
        String jdbcUrl = POSTGRES.getJdbcUrl();
        String user = POSTGRES.getUsername();
        String pass = POSTGRES.getPassword();

        String pbkdf2Hash = PasswordHashes.pbkdf2StorageFormat("pg-pbkdf2", "salt-pg", 10_000);
        String bcryptHash = BCrypt.hashpw("pg-bcrypt", BCrypt.gensalt(4));

        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, pass);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE mqtt_users (username TEXT PRIMARY KEY, password_hash TEXT NOT NULL)");
            stmt.execute("CREATE TABLE mqtt_telemetry (rule_id TEXT, client_id TEXT, topic TEXT, temp DOUBLE PRECISION, payload_json TEXT)");
            try (PreparedStatement insert = conn.prepareStatement("INSERT INTO mqtt_users(username, password_hash) VALUES (?, ?)")) {
                insert.setString(1, "alice");
                insert.setString(2, pbkdf2Hash);
                insert.executeUpdate();
                insert.setString(1, "bob");
                insert.setString(2, bcryptHash);
                insert.executeUpdate();
            }
        }

        AuthProperties authProps = new AuthProperties();
        authProps.setPostgresqlUrl(jdbcUrl);
        authProps.setPostgresqlUser(user);
        authProps.setPostgresqlPassword(pass);
        authProps.setPostgresqlQuery("SELECT password_hash FROM mqtt_users WHERE username = ?");

        JdbcAuthProvider authProvider = JdbcAuthProvider.postgresql(authProps);
        try {
            assertEquals(AuthDecision.ALLOW,
                authProvider.authenticateResult(new AuthRequest("c1", "alice", "pg-pbkdf2")).decision());
            assertEquals(AuthDecision.ALLOW,
                authProvider.authenticateResult(new AuthRequest("c2", "bob", "pg-bcrypt")).decision());
            assertEquals(AuthDecision.DENY,
                authProvider.authenticateResult(new AuthRequest("c1", "alice", "bad-pass")).decision());
            assertEquals(AuthDecision.NOT_FOUND,
                authProvider.authenticateResult(new AuthRequest("c3", "charlie", "pass")).decision());
        } finally {
            authProvider.close();
        }

        try (JdbcBatchedRuleSink sink = new JdbcBatchedRuleSink(
            "pg-tc-sink",
            jdbcUrl,
            user,
            pass,
            "INSERT INTO mqtt_telemetry(rule_id, client_id, topic, temp, payload_json) VALUES (?, ?, ?, ?, ?)",
            List.of("ruleid", "clientid", "topic", "temp", "_json"),
            4
        )) {
            for (int i = 1; i <= 5; i++) {
                assertTrue(sink.accept(new RuleActionEvent(
                    "rule-pg",
                    "devices/pg-" + i + "/telemetry",
                    "pg-client-" + i,
                    Map.of("temp", 20.0 + i, "seq", i),
                    System.currentTimeMillis()
                )));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (sink.metrics().delivered() < 5 && System.nanoTime() < deadline) {
                Thread.sleep(25L);
            }
            assertEquals(5L, sink.metrics().delivered());
            assertEquals(0L, sink.metrics().deadLetter());
        }

        try (Connection conn = DriverManager.getConnection(jdbcUrl, user, pass);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*), SUM(temp) FROM mqtt_telemetry")) {
            assertTrue(rs.next());
            assertEquals(5, rs.getInt(1));
            assertEquals(115.0, rs.getDouble(2), 0.001);
        }
    }

    @Test
    void shouldDeliverRuleSinkAndMessageBridgeToRealKafkaContainer() throws Exception {
        String bootstrap = KAFKA.getBootstrapServers();
        String ruleTopic = "jmqx-rules-telemetry";
        String bridgeTopic = "jmqx-bridge-events";

        Properties adminProps = new Properties();
        adminProps.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        try (AdminClient admin = AdminClient.create(adminProps)) {
            admin.createTopics(List.of(
                new NewTopic(ruleTopic, 1, (short) 1),
                new NewTopic(bridgeTopic, 1, (short) 1)
            )).all().get(15, TimeUnit.SECONDS);
        }

        try (KafkaBatchedRuleSink ruleSink = new KafkaBatchedRuleSink(
            "kafka-tc-sink", bootstrap, ruleTopic, "clientid", "all", "none"
        )) {
            for (int i = 1; i <= 3; i++) {
                assertTrue(ruleSink.accept(new RuleActionEvent(
                    "rule-k",
                    "devices/k-" + i + "/temp",
                    "k-client-" + i,
                    Map.of("temp", 30 + i, "unit", "C"),
                    System.currentTimeMillis()
                )));
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (ruleSink.metrics().delivered() < 3 && System.nanoTime() < deadline) {
                Thread.sleep(25L);
            }
            assertEquals(3L, ruleSink.metrics().delivered());
            assertEquals(0L, ruleSink.metrics().deadLetter());
        }

        BridgeProperties bridgeProps = new BridgeProperties();
        bridgeProps.setKafkaBootstrapServers(bootstrap);
        bridgeProps.setKafkaTopic(bridgeTopic);
        bridgeProps.setKafkaAcks("all");
        bridgeProps.setKafkaCompressionType("none");
        bridgeProps.setKafkaClientId("jmqx-tc-bridge");

        try (KafkaMessageBridge bridge = new KafkaMessageBridge(bridgeProps)) {
            bridge.publish(new BridgeMessage(
                "bridge-c1", "factory/line1/status", "ok-1".getBytes(StandardCharsets.UTF_8), 1, false, 1_700_000_000_001L
            ));
            bridge.publish(new BridgeMessage(
                "bridge-c2", "factory/line2/status", "ok-2".getBytes(StandardCharsets.UTF_8), 0, true, 1_700_000_000_002L
            ));
        }

        List<ConsumerRecord<String, String>> ruleRecords = consumeAll(bootstrap, ruleTopic, 3, "jmqx-tc-rule-cg");
        assertEquals(3, ruleRecords.size());
        assertTrue(ruleRecords.stream().anyMatch(r -> "k-client-1".equals(r.key()) && r.value().contains("\"temp\":31")));
        assertTrue(ruleRecords.stream().anyMatch(r -> "k-client-3".equals(r.key()) && r.value().contains("\"temp\":33")));

        List<ConsumerRecord<String, byte[]>> bridgeRecords = consumeAllBytes(bootstrap, bridgeTopic, 2, "jmqx-tc-bridge-cg");
        assertEquals(2, bridgeRecords.size());
        ConsumerRecord<String, byte[]> first = bridgeRecords.stream()
            .filter(r -> "factory/line1/status".equals(r.key()))
            .findFirst()
            .orElseThrow();
        assertEquals("ok-1", new String(first.value(), StandardCharsets.UTF_8));
        assertEquals("factory/line1/status", headerValue(first, "mqtt-topic"));
        assertEquals("bridge-c1", headerValue(first, "mqtt-client-id"));
        assertEquals("1", headerValue(first, "mqtt-qos"));
    }

    private static List<ConsumerRecord<String, String>> consumeAll(
        String bootstrap, String topic, int expected, String groupId
    ) {
        Properties props = baseConsumerProps(bootstrap, groupId);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        List<ConsumerRecord<String, String>> out = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (out.size() < expected && System.nanoTime() < deadline) {
                ConsumerRecords<String, String> polled = consumer.poll(Duration.ofMillis(250));
                polled.forEach(out::add);
            }
        }
        return out;
    }

    private static List<ConsumerRecord<String, byte[]>> consumeAllBytes(
        String bootstrap, String topic, int expected, String groupId
    ) {
        Properties props = baseConsumerProps(bootstrap, groupId);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class.getName());
        List<ConsumerRecord<String, byte[]>> out = new ArrayList<>();
        try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
            while (out.size() < expected && System.nanoTime() < deadline) {
                ConsumerRecords<String, byte[]> polled = consumer.poll(Duration.ofMillis(250));
                polled.forEach(out::add);
            }
        }
        return out;
    }

    private static Properties baseConsumerProps(String bootstrap, String groupId) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        return props;
    }

    private static String headerValue(ConsumerRecord<?, ?> record, String name) {
        var header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
