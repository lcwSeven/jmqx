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

package com.jmqx;

import com.jmqx.acl.AclAuthorizerFactory;
import com.jmqx.acl.AclProperties;
import com.jmqx.acl.ReloadableAclAuthorizer;
import com.jmqx.admin.embedded.EmbeddedAdminStateStore;
import com.jmqx.auth.AuthProperties;
import com.jmqx.auth.AuthProviderFactory;
import com.jmqx.auth.ReloadableAuthProvider;
import com.jmqx.bridge.BridgeProperties;
import com.jmqx.bridge.MessageBridgeFactory;
import com.jmqx.bridge.ReloadableMessageBridge;
import com.jmqx.broker.core.MqttBrokerMessageHandler;
import com.jmqx.config.JmqxConfigMappers;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds initial admin configuration models from YAML properties and applies
 * synchronized hot-reloads to live Auth, ACL, and Bridge delegates.
 */
final class BrokerConfigApplier {
    private BrokerConfigApplier() {
    }

    static EmbeddedAdminStateStore.SecurityConfig buildInitialSecurityConfig(
        AuthProperties authProperties,
        AclProperties aclProperties
    ) {
        List<String> authChain = JmqxConfigMappers.resolveAuthChain(authProperties);
        List<String> aclChain = JmqxConfigMappers.resolveAclChain(aclProperties);
        boolean authEnabled = !authChain.isEmpty() && !"allow_all".equalsIgnoreCase(JmqxConfigMappers.firstOrEmpty(authChain));
        boolean aclEnabled = !aclChain.isEmpty();
        long cacheTtlMs = Math.max(authProperties.getCacheMillis(), aclProperties.getCacheMillis());
        return new EmbeddedAdminStateStore.SecurityConfig(
            aclEnabled,
            aclChain,
            aclProperties.isDefaultAllow(),
            new EmbeddedAdminStateStore.AclHttpConfig(
                aclProperties.getHttpUrl(),
                aclProperties.getHttpTimeoutMs(),
                aclProperties.getHttpBodyTemplate()
            ),
            new EmbeddedAdminStateStore.AclFileConfig(aclProperties.getFilePath()),
            new EmbeddedAdminStateStore.AclRedisConfig(
                aclProperties.getRedisHost(),
                aclProperties.getRedisPort(),
                aclProperties.getRedisPassword(),
                aclProperties.getRedisDb(),
                aclProperties.getRedisKeyPrefix(),
                aclProperties.getRedisTimeoutMs()
            ),
            authEnabled,
            authChain,
            Math.max(cacheTtlMs, 0),
            new EmbeddedAdminStateStore.AuthHttpConfig(
                authProperties.getHttpMethod(),
                authProperties.getHttpUrl(),
                authProperties.getHttpHeaders(),
                authProperties.isHttpTlsEnabled(),
                authProperties.getHttpBodyTemplate(),
                authProperties.getHttpPoolSize(),
                authProperties.getHttpRateLimitPerSecond(),
                authProperties.getHttpRequestTimeoutMs(),
                authProperties.getHttpConnectTimeoutMs(),
                authProperties.getHttpPipelineCount()
            ),
            new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig(
                authProperties.getBuiltInDatabaseAccountType(),
                authProperties.getBuiltInDatabasePasswordHashAlgorithm(),
                authProperties.getBuiltInDatabaseSaltPosition()
            ),
            new EmbeddedAdminStateStore.AuthRedisConfig(
                authProperties.getRedisHost(),
                authProperties.getRedisPort(),
                authProperties.getRedisPassword(),
                authProperties.getRedisDb(),
                authProperties.getRedisKeyPrefix(),
                authProperties.getRedisTimeoutMs()
            ),
            new EmbeddedAdminStateStore.AuthMysqlConfig(
                authProperties.getMysqlUrl(),
                authProperties.getMysqlUser(),
                authProperties.getMysqlPassword(),
                authProperties.getMysqlQuery(),
                authProperties.getMysqlPoolMinIdle(),
                authProperties.getMysqlPoolMaxSize(),
                authProperties.getMysqlPoolConnectionTimeoutMs(),
                authProperties.getMysqlPoolIdleTimeoutMs(),
                authProperties.getMysqlPoolMaxLifetimeMs()
            ),
            new EmbeddedAdminStateStore.AuthPostgresqlConfig(
                authProperties.getPostgresqlUrl(),
                authProperties.getPostgresqlUser(),
                authProperties.getPostgresqlPassword(),
                authProperties.getPostgresqlQuery(),
                authProperties.getPostgresqlPoolMinIdle(),
                authProperties.getPostgresqlPoolMaxSize(),
                authProperties.getPostgresqlPoolConnectionTimeoutMs(),
                authProperties.getPostgresqlPoolIdleTimeoutMs(),
                authProperties.getPostgresqlPoolMaxLifetimeMs()
            )
        );
    }

    static EmbeddedAdminStateStore.ClusterConfig buildInitialClusterConfig(BrokerStartupContext.StartupContext context) {
        List<String> coreNodes = new ArrayList<>(context.clusterRoleProvider().coreEndpoints());
        if (coreNodes.isEmpty()) {
            coreNodes.add(context.clusterSettings().coreBindHost() + ":" + context.clusterSettings().coreBindPort());
        }
        return new EmbeddedAdminStateStore.ClusterConfig(coreNodes, List.of(), true, context.sharedMaxSubscribers());
    }

    static EmbeddedAdminStateStore.BridgeConfig buildInitialBridgeConfig(BridgeProperties bridgeProperties) {
        List<String> configuredTypes = splitCommaList(bridgeProperties.getTypes());
        boolean bridgeEnabled = bridgeProperties.isEnabled();
        return new EmbeddedAdminStateStore.BridgeConfig(
            bridgeEnabled,
            configuredTypes,
            splitCommaList(bridgeProperties.getTopicFilters()),
            bridgeProperties.isAsync(),
            bridgeProperties.getAsyncQueueCapacity(),
            bridgeProperties.getAsyncWorkerCount(),
            new EmbeddedAdminStateStore.BridgeKafkaConfig(
                bridgeEnabled && configuredTypes.contains("kafka"),
                bridgeProperties.getKafkaBootstrapServers(),
                bridgeProperties.getKafkaTopic(),
                splitCommaList(bridgeProperties.getKafkaSourceTopicFilters()),
                bridgeProperties.getKafkaAcks(),
                bridgeProperties.getKafkaClientId(),
                bridgeProperties.getKafkaCompressionType()
            ),
            new EmbeddedAdminStateStore.BridgeRocketmqConfig(
                bridgeEnabled && configuredTypes.contains("rocketmq"),
                bridgeProperties.getRocketmqNameServer(),
                bridgeProperties.getRocketmqProducerGroup(),
                bridgeProperties.getRocketmqTopic(),
                splitCommaList(bridgeProperties.getRocketmqSourceTopicFilters()),
                bridgeProperties.isRocketmqSyncSend(),
                bridgeProperties.getRocketmqTimeoutMs()
            ),
            new EmbeddedAdminStateStore.BridgeMysqlConfig(
                bridgeEnabled && configuredTypes.contains("mysql"),
                bridgeProperties.getMysqlDriver(),
                bridgeProperties.getMysqlUrl(),
                bridgeProperties.getMysqlUser(),
                bridgeProperties.getMysqlPassword(),
                bridgeProperties.getMysqlTable(),
                splitCommaList(bridgeProperties.getMysqlSourceTopicFilters()),
                bridgeProperties.isMysqlAutoCreateTable(),
                bridgeProperties.getMysqlPoolMinIdle(),
                bridgeProperties.getMysqlPoolMaxSize(),
                bridgeProperties.getMysqlPoolConnectionTimeoutMs(),
                bridgeProperties.getMysqlPoolIdleTimeoutMs(),
                bridgeProperties.getMysqlPoolMaxLifetimeMs()
            )
        );
    }

    static void applyRuntimeSecurityConfig(
        AuthProperties authProperties,
        AclProperties aclProperties,
        ReloadableAuthProvider reloadableAuthProvider,
        ReloadableAclAuthorizer reloadableAclAuthorizer,
        EmbeddedAdminStateStore.SecurityConfig securityConfig
    ) {
        if (securityConfig == null) {
            return;
        }
        int cacheMillis = (int) Math.max(0, Math.min(Integer.MAX_VALUE, securityConfig.cacheTtlMs()));
        synchronized (BrokerConfigApplier.class) {
            authProperties.setCacheMillis(cacheMillis);
            aclProperties.setCacheMillis(cacheMillis);

            List<String> authChain = normalizePluginList(securityConfig.authChain());
            authProperties.setChain(securityConfig.authEnabled() ? String.join(",", authChain) : "");
            authProperties.setHttpMethod(securityConfig.authHttp().method());
            authProperties.setHttpUrl(securityConfig.authHttp().url());
            authProperties.setHttpHeaders(securityConfig.authHttp().headersText());
            authProperties.setHttpTlsEnabled(securityConfig.authHttp().tlsEnabled());
            authProperties.setHttpBodyTemplate(securityConfig.authHttp().bodyTemplate());
            authProperties.setHttpPoolSize(securityConfig.authHttp().poolSize());
            authProperties.setHttpRateLimitPerSecond(securityConfig.authHttp().rateLimitPerSecond());
            authProperties.setHttpRequestTimeoutMs(securityConfig.authHttp().requestTimeoutMs());
            authProperties.setHttpConnectTimeoutMs(securityConfig.authHttp().connectTimeoutMs());
            authProperties.setHttpPipelineCount(securityConfig.authHttp().pipelineCount());
            authProperties.setBuiltInDatabaseAccountType(securityConfig.authBuiltInDatabase().accountType());
            authProperties.setBuiltInDatabasePasswordHashAlgorithm(securityConfig.authBuiltInDatabase().passwordHashAlgorithm());
            authProperties.setBuiltInDatabaseSaltPosition(securityConfig.authBuiltInDatabase().saltPosition());
            authProperties.setRedisHost(securityConfig.authRedis().host());
            authProperties.setRedisPort(securityConfig.authRedis().port());
            authProperties.setRedisPassword(securityConfig.authRedis().password());
            authProperties.setRedisDb(securityConfig.authRedis().db());
            authProperties.setRedisKeyPrefix(securityConfig.authRedis().keyPrefix());
            authProperties.setRedisTimeoutMs(securityConfig.authRedis().timeoutMs());
            authProperties.setMysqlUrl(securityConfig.authMysql().url());
            authProperties.setMysqlUser(securityConfig.authMysql().user());
            authProperties.setMysqlPassword(securityConfig.authMysql().password());
            authProperties.setMysqlQuery(securityConfig.authMysql().query());
            authProperties.setMysqlPoolMinIdle(securityConfig.authMysql().poolMinIdle());
            authProperties.setMysqlPoolMaxSize(securityConfig.authMysql().poolMaxSize());
            authProperties.setMysqlPoolConnectionTimeoutMs(securityConfig.authMysql().poolConnectionTimeoutMs());
            authProperties.setMysqlPoolIdleTimeoutMs(securityConfig.authMysql().poolIdleTimeoutMs());
            authProperties.setMysqlPoolMaxLifetimeMs(securityConfig.authMysql().poolMaxLifetimeMs());
            authProperties.setPostgresqlUrl(securityConfig.authPostgresql().url());
            authProperties.setPostgresqlUser(securityConfig.authPostgresql().user());
            authProperties.setPostgresqlPassword(securityConfig.authPostgresql().password());
            authProperties.setPostgresqlQuery(securityConfig.authPostgresql().query());
            authProperties.setPostgresqlPoolMinIdle(securityConfig.authPostgresql().poolMinIdle());
            authProperties.setPostgresqlPoolMaxSize(securityConfig.authPostgresql().poolMaxSize());
            authProperties.setPostgresqlPoolConnectionTimeoutMs(securityConfig.authPostgresql().poolConnectionTimeoutMs());
            authProperties.setPostgresqlPoolIdleTimeoutMs(securityConfig.authPostgresql().poolIdleTimeoutMs());
            authProperties.setPostgresqlPoolMaxLifetimeMs(securityConfig.authPostgresql().poolMaxLifetimeMs());

            List<String> aclChain = normalizePluginList(securityConfig.aclChain());
            aclProperties.setDefaultAllow(securityConfig.aclDefaultAllow());
            aclProperties.setHttpUrl(securityConfig.aclHttp().url());
            aclProperties.setHttpTimeoutMs(securityConfig.aclHttp().timeoutMs());
            aclProperties.setHttpBodyTemplate(securityConfig.aclHttp().bodyTemplate());
            aclProperties.setFilePath(securityConfig.aclFile().path());
            aclProperties.setRedisHost(securityConfig.aclRedis().host());
            aclProperties.setRedisPort(securityConfig.aclRedis().port());
            aclProperties.setRedisPassword(securityConfig.aclRedis().password());
            aclProperties.setRedisDb(securityConfig.aclRedis().db());
            aclProperties.setRedisKeyPrefix(securityConfig.aclRedis().keyPrefix());
            aclProperties.setRedisTimeoutMs(securityConfig.aclRedis().timeoutMs());
            aclProperties.setChain((!securityConfig.aclEnabled() || aclChain.isEmpty()) ? "" : String.join(",", aclChain));

            reloadableAuthProvider.setDelegate(AuthProviderFactory.create(authProperties));
            reloadableAclAuthorizer.setDelegate(AclAuthorizerFactory.create(aclProperties));
        }
    }

    static void applyRuntimeBridgeConfig(
        BridgeProperties bridgeProperties,
        ReloadableMessageBridge reloadableMessageBridge,
        MqttBrokerMessageHandler brokerMessageHandler,
        EmbeddedAdminStateStore.BridgeConfig bridgeConfig
    ) {
        if (bridgeProperties == null || reloadableMessageBridge == null || bridgeConfig == null) {
            return;
        }
        synchronized (BrokerConfigApplier.class) {
            List<String> activeTypes = new ArrayList<>();
            if (bridgeConfig.types().contains("kafka") && bridgeConfig.kafka().enabled()) {
                activeTypes.add("kafka");
            }
            if (bridgeConfig.types().contains("rocketmq") && bridgeConfig.rocketmq().enabled()) {
                activeTypes.add("rocketmq");
            }
            if (bridgeConfig.types().contains("mysql") && bridgeConfig.mysql().enabled()) {
                activeTypes.add("mysql");
            }
            boolean bridgeEnabled = bridgeConfig.enabled() && !activeTypes.isEmpty();

            bridgeProperties.setEnabled(bridgeEnabled);
            bridgeProperties.setTypes(String.join(",", activeTypes));
            bridgeProperties.setTopicFilters(String.join(",", bridgeConfig.topicFilters()));
            bridgeProperties.setAsync(bridgeConfig.asyncEnabled());
            bridgeProperties.setAsyncQueueCapacity(bridgeConfig.asyncQueueCapacity());
            bridgeProperties.setAsyncWorkerCount(bridgeConfig.asyncWorkerCount());
            bridgeProperties.setKafkaBootstrapServers(bridgeConfig.kafka().bootstrapServers());
            bridgeProperties.setKafkaTopic(bridgeConfig.kafka().topic());
            bridgeProperties.setKafkaSourceTopicFilters(String.join(",", bridgeConfig.kafka().sourceTopicFilters()));
            bridgeProperties.setKafkaAcks(bridgeConfig.kafka().acks());
            bridgeProperties.setKafkaClientId(bridgeConfig.kafka().clientId());
            bridgeProperties.setKafkaCompressionType(bridgeConfig.kafka().compressionType());
            bridgeProperties.setRocketmqNameServer(bridgeConfig.rocketmq().nameServer());
            bridgeProperties.setRocketmqProducerGroup(bridgeConfig.rocketmq().producerGroup());
            bridgeProperties.setRocketmqTopic(bridgeConfig.rocketmq().topic());
            bridgeProperties.setRocketmqSourceTopicFilters(String.join(",", bridgeConfig.rocketmq().sourceTopicFilters()));
            bridgeProperties.setRocketmqSyncSend(bridgeConfig.rocketmq().syncSend());
            bridgeProperties.setRocketmqTimeoutMs(bridgeConfig.rocketmq().timeoutMs());
            bridgeProperties.setMysqlDriver(bridgeConfig.mysql().driver());
            bridgeProperties.setMysqlUrl(bridgeConfig.mysql().url());
            bridgeProperties.setMysqlUser(bridgeConfig.mysql().user());
            bridgeProperties.setMysqlPassword(bridgeConfig.mysql().password());
            bridgeProperties.setMysqlTable(bridgeConfig.mysql().table());
            bridgeProperties.setMysqlSourceTopicFilters(String.join(",", bridgeConfig.mysql().sourceTopicFilters()));
            bridgeProperties.setMysqlAutoCreateTable(bridgeConfig.mysql().autoCreateTable());
            bridgeProperties.setMysqlPoolMinIdle(bridgeConfig.mysql().poolMinIdle());
            bridgeProperties.setMysqlPoolMaxSize(bridgeConfig.mysql().poolMaxSize());
            bridgeProperties.setMysqlPoolConnectionTimeoutMs(bridgeConfig.mysql().poolConnectionTimeoutMs());
            bridgeProperties.setMysqlPoolIdleTimeoutMs(bridgeConfig.mysql().poolIdleTimeoutMs());
            bridgeProperties.setMysqlPoolMaxLifetimeMs(bridgeConfig.mysql().poolMaxLifetimeMs());

            reloadableMessageBridge.setDelegate(MessageBridgeFactory.create(bridgeProperties));
            if (brokerMessageHandler != null) {
                brokerMessageHandler.updateBridgeSettings(bridgeEnabled, String.join(",", bridgeConfig.topicFilters()));
            }
        }
    }

    static List<String> splitCommaList(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String item : raw.split(",")) {
            if (item != null && !item.isBlank()) {
                result.add(item.trim());
            }
        }
        return result;
    }

    static List<String> normalizePluginList(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String item : raw) {
            if (item == null || item.isBlank()) {
                continue;
            }
            String normalized = item.trim().toLowerCase();
            if (!"allow_all".equals(normalized)) {
                result.add(normalized);
            }
        }
        return result;
    }
}
