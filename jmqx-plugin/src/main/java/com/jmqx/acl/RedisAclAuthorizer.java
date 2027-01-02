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

package com.jmqx.acl;

import com.jmqx.redis.LettuceRedisClient;
import io.lettuce.core.KeyValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Redis ACL authorizer backed by a multiplexed Lettuce persistent connection.
 * Batches the 6 candidate rules into a single {@code MGET} round trip, eliminating sequential RTTs and per-request socket creation.
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class RedisAclAuthorizer implements AclAuthorizer {
    private static final Logger LOG = Logger.getLogger(RedisAclAuthorizer.class.getName());

    private final String keyPrefix;
    private final LettuceRedisClient redisClient;

    public RedisAclAuthorizer(AclProperties properties) {
        this(
                properties.getRedisKeyPrefix(),
                new LettuceRedisClient(
                        properties.getRedisHost(),
                        properties.getRedisPort(),
                        properties.getRedisPassword(),
                        properties.getRedisDb(),
                        properties.getRedisTimeoutMs()
                )
        );
    }

    public RedisAclAuthorizer(String keyPrefix, LettuceRedisClient redisClient) {
        this.keyPrefix = keyPrefix == null ? "" : keyPrefix;
        this.redisClient = redisClient;
    }

    @Override
    public AclDecision authorize(AclRequest request) {
        List<String> keys = buildKeys(request);
        try {
            return evaluateValues(redisClient.mget(keys));
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Redis ACL request failed: " + e.getMessage(), e);
            return AclDecision.NOT_FOUND;
        }
    }

    @Override
    public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        List<String> keys = buildKeys(request);
        return redisClient.mgetAsync(keys)
                .thenApply(RedisAclAuthorizer::evaluateValues)
                .exceptionally(e -> {
                    LOG.log(Level.WARNING, "Redis async ACL request failed: " + e.getMessage(), e);
                    return AclDecision.NOT_FOUND;
                });
    }

    @Override
    public void close() {
        redisClient.close();
    }

    private static AclDecision evaluateValues(List<KeyValue<String, String>> values) {
        if (values == null || values.isEmpty()) {
            return AclDecision.NOT_FOUND;
        }
        for (KeyValue<String, String> kv : values) {
            if (kv == null || !kv.hasValue()) {
                continue;
            }
            String normalized = kv.getValue().trim().toLowerCase(Locale.ROOT);
            if ("allow".equals(normalized) || "true".equals(normalized) || "1".equals(normalized)) {
                return AclDecision.ALLOW;
            }
            if ("deny".equals(normalized) || "false".equals(normalized) || "0".equals(normalized)) {
                return AclDecision.DENY;
            }
        }
        return AclDecision.NOT_FOUND;
    }

    private List<String> buildKeys(AclRequest request) {
        String action = request.getAction().name().toLowerCase(Locale.ROOT);
        String username = safe(request.getUsername());
        String topic = safe(request.getTopic());
        List<String> keys = new ArrayList<>(6);
        keys.add(keyPrefix + ":" + action + ":" + username + ":" + topic);
        keys.add(keyPrefix + ":" + action + ":" + username + ":*");
        keys.add(keyPrefix + ":" + action + ":*:" + topic);
        keys.add(keyPrefix + ":" + action + ":*:*");
        keys.add(keyPrefix + ":*:" + username + ":" + topic);
        keys.add(keyPrefix + ":*:*:*");
        return keys;
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "anonymous" : value;
    }
}
