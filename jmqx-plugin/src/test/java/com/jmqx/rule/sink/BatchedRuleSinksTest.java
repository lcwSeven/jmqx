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

package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BatchedRuleSinksTest {

    @Test
    void kafkaSinkRendersTopicTemplateAndDeliversBatch() throws Exception {
        MockProducer<String, String> mockProducer = new MockProducer<>(
                true, new StringSerializer(), new StringSerializer()
        );
        try (KafkaBatchedRuleSink sink = new KafkaBatchedRuleSink(
                "kafka-test", mockProducer, "alerts-${clientid}", "clientid", 64, 16, 20L, 1
        )) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("temp", 92);
            assertTrue(sink.accept(new RuleActionEvent("r1", "sensors/a/data", "dev-01", payload, System.currentTimeMillis())));
            assertTrue(sink.accept(new RuleActionEvent("r1", "sensors/b/data", "dev-02", Map.of("temp", 88), System.currentTimeMillis())));

            waitForDelivered(sink, 2L);
            List<ProducerRecord<String, String>> history = mockProducer.history();
            assertEquals(2, history.size());
            assertEquals("alerts-dev-01", history.get(0).topic());
            assertEquals("dev-01", history.get(0).key());
            assertEquals("{\"temp\":92}", history.get(0).value());
            assertEquals("alerts-dev-02", history.get(1).topic());
        }
    }

    @Test
    void jdbcSinkBindsParametersAndExecutesBatch() throws Exception {
        List<List<Object>> capturedRows = new ArrayList<>();
        List<Object> currentParams = new ArrayList<>();
        AtomicInteger executeBatchCount = new AtomicInteger(0);
        AtomicInteger commitCount = new AtomicInteger(0);

        PreparedStatement statementProxy = (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "setObject" -> {
                        int idx = ((Integer) args[0]) - 1;
                        while (currentParams.size() <= idx) {
                            currentParams.add(null);
                        }
                        currentParams.set(idx, args[1]);
                        yield null;
                    }
                    case "addBatch" -> {
                        capturedRows.add(new ArrayList<>(currentParams));
                        currentParams.clear();
                        yield null;
                    }
                    case "executeBatch" -> {
                        executeBatchCount.incrementAndGet();
                        yield new int[capturedRows.size()];
                    }
                    case "close" -> null;
                    default -> defaultValue(method.getReturnType());
                }
        );

        Connection connectionProxy = (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getAutoCommit" -> true;
                    case "setAutoCommit", "rollback", "close" -> null;
                    case "prepareStatement" -> statementProxy;
                    case "commit" -> {
                        commitCount.incrementAndGet();
                        yield null;
                    }
                    default -> defaultValue(method.getReturnType());
                }
        );

        DataSource dataSourceProxy = (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> "getConnection".equals(method.getName())
                        ? connectionProxy
                        : defaultValue(method.getReturnType())
        );

        try (JdbcBatchedRuleSink sink = new JdbcBatchedRuleSink(
                "jdbc-test",
                dataSourceProxy,
                false,
                "INSERT INTO alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
                List.of("clientid", "temp", "_json"),
                64,
                16,
                20L,
                1
        )) {
            assertTrue(sink.accept(new RuleActionEvent("r1", "sensors/1", "dev-1", Map.of("temp", 95), System.currentTimeMillis())));
            assertTrue(sink.accept(new RuleActionEvent("r1", "sensors/2", "dev-2", Map.of("temp", 99), System.currentTimeMillis())));

            waitForDelivered(sink, 2L);
            assertEquals(2, capturedRows.size());
            assertEquals("dev-1", capturedRows.get(0).get(0));
            assertEquals(95, capturedRows.get(0).get(1));
            assertEquals("{\"temp\":95}", capturedRows.get(0).get(2));
            assertTrue(executeBatchCount.get() >= 1);
            assertTrue(commitCount.get() >= 1);
        }
    }

    private static void waitForDelivered(RuleSink sink, long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3000L;
        while (System.currentTimeMillis() < deadline) {
            if (sink.metrics().delivered() >= expected) {
                return;
            }
            Thread.sleep(20L);
        }
        assertEquals(expected, sink.metrics().delivered(), "timed out waiting for async sink delivery");
    }

    private static Object defaultValue(Class<?> returnType) {
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        return null;
    }
}
