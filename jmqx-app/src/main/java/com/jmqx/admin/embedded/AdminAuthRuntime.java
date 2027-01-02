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

package com.jmqx.admin.embedded;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Runtime configuration for admin accounts.
 *
 * @author liucaiwen
 * @since 2026-04-13
 */
public final class AdminAuthRuntime {
    /** Well-known factory default; a fresh deployment replaces it with a generated password. */
    public static final String DEFAULT_PASSWORD = "public";

    private volatile Config current;
    /**
     * Credential of the admin console's live-data MQTT connection. It is random per process and handed
     * only to authenticated admins (via the session API), so the admin password itself is never sent
     * over the MQTT/WebSocket listener.
     */
    private final String dashboardToken = randomToken();

    public AdminAuthRuntime(Config initial) {
        this.current = initial == null ? Config.defaults() : initial.normalize();
    }

    public Config current() {
        return current;
    }

    public String dashboardToken() {
        return dashboardToken;
    }

    /** Whether the given password is this process's dashboard token (constant-time). */
    public boolean matchesDashboardToken(String password) {
        return constantTimeEquals(dashboardToken, password);
    }

    public void update(Config config) {
        this.current = config == null ? Config.defaults() : config.normalize();
    }

    public boolean isAuthRequired() {
        return !current.username().isBlank();
    }

    public boolean matches(String username, String password) {
        Config config = current;
        // Constant-time comparison: a plain String.equals short-circuits on the first differing byte.
        return constantTimeEquals(config.username(), username)
            && constantTimeEquals(config.password(), password);
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        String actual = provided == null ? "" : provided;
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    /** 256-bit random value, hex encoded (URL/log safe, no quoting needed anywhere). */
    public static String randomToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return hex.toString();
    }

    public record Config(
            String username,
            String password,
            String role
    ) {
        public Config normalize() {
            return new Config(
                    normalize(username, "admin"),
                    // A blank password would otherwise match an empty login; fall back to the default.
                    (password == null || password.isBlank()) ? DEFAULT_PASSWORD : password,
                    normalize(role, "super_admin")
            );
        }

        public static Config defaults() {
            return new Config("admin", DEFAULT_PASSWORD, "super_admin");
        }

        private static String normalize(String value, String defaultValue) {
            if (value == null || value.isBlank()) {
                return defaultValue;
            }
            return value.trim();
        }
    }
}
