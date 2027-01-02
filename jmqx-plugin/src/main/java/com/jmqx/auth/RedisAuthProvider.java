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

package com.jmqx.auth;

import com.jmqx.protocol.AuthResult;
import com.jmqx.redis.LettuceRedisClient;

import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Redis authentication provider backed by a multiplexed Lettuce persistent connection.
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class RedisAuthProvider implements AuthProvider {
    private static final Logger LOG = Logger.getLogger(RedisAuthProvider.class.getName());

    private final String keyPrefix;
    private final LettuceRedisClient redisClient;

    public RedisAuthProvider(AuthProperties properties) {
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

    public RedisAuthProvider(String keyPrefix, LettuceRedisClient redisClient) {
        this.keyPrefix = keyPrefix == null ? "" : keyPrefix;
        this.redisClient = redisClient;
    }

    @Override
    public AuthResult authenticateResult(AuthRequest request) {
        String username = request.getUsername();
        if (username == null || username.isBlank()) {
            return AuthResult.deny();
        }
        try {
            String expected = redisClient.get(keyPrefix + ":" + username);
            return evaluatePassword(expected, request.getPassword());
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Redis auth request failed: " + e.getMessage(), e);
            return AuthResult.deny();
        }
    }

    @Override
    public CompletableFuture<AuthResult> authenticateAsync(AuthRequest request) {
        String username = request.getUsername();
        if (username == null || username.isBlank()) {
            return CompletableFuture.completedFuture(AuthResult.deny());
        }
        return redisClient.getAsync(keyPrefix + ":" + username)
                .thenApply(expected -> evaluatePassword(expected, request.getPassword()))
                .exceptionally(e -> {
                    LOG.log(Level.WARNING, "Redis async auth request failed: " + e.getMessage(), e);
                    return AuthResult.deny();
                });
    }

    @Override
    public void close() {
        redisClient.close();
    }

    private static AuthResult evaluatePassword(String expected, String provided) {
        if (expected == null) {
            return AuthResult.notFound();
        }
        // Plain text or a self-describing hash (pbkdf2-sha256$..., sha256$..., bcrypt): see PasswordHashes.
        return PasswordHashes.verify(provided, expected) ? AuthResult.allow() : AuthResult.deny();
    }
}
