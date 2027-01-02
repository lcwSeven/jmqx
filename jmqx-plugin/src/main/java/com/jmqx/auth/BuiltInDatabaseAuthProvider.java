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
import org.mindrot.jbcrypt.BCrypt;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Built-in database authentication backed by a persistent RocksDB handle (and optional UnifiedRocksDbEngine column family).
 * Supports a thread-switch-free fast path: plain/md5/sha/sha256/sha512 return directly on the EventLoop on read-through cache hits,
 * while slow hashes such as bcrypt/pbkdf2 automatically fall back to the async authentication thread pool.
 *
 * @author liucaiwen
 * @since 2026/4/13
 */
public class BuiltInDatabaseAuthProvider implements AuthProvider {
    private static final Logger LOG = Logger.getLogger(BuiltInDatabaseAuthProvider.class.getName());

    private final BuiltInUserStore store;
    private final String accountType;
    private final String passwordHashAlgorithm;
    private final String saltPosition;
    private final boolean fastHashAlgorithm;

    public BuiltInDatabaseAuthProvider(AuthProperties properties) {
        this(
                BuiltInUserStoreRegistry.getOrOpen(properties.getBuiltInDatabasePath()),
                properties.getBuiltInDatabaseAccountType(),
                properties.getBuiltInDatabasePasswordHashAlgorithm(),
                properties.getBuiltInDatabaseSaltPosition()
        );
    }

    public BuiltInDatabaseAuthProvider(
            BuiltInUserStore store,
            String accountType,
            String passwordHashAlgorithm,
            String saltPosition
    ) {
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        this.store = store;
        this.accountType = normalize(accountType, "username");
        this.passwordHashAlgorithm = normalize(passwordHashAlgorithm, "plain");
        this.saltPosition = normalize(saltPosition, "disable");
        this.fastHashAlgorithm = switch (this.passwordHashAlgorithm) {
            case "plain", "md5", "sha", "sha256", "sha512" -> true;
            default -> false;
        };
    }

    @Override
    public AuthResult tryAuthenticateFast(AuthRequest request) {
        if (!fastHashAlgorithm) {
            return null;
        }
        return authenticateResult(request);
    }

    @Override
    public AuthResult authenticateResult(AuthRequest request) {
        String principal = resolvePrincipal(request);
        if (principal == null || principal.isBlank()) {
            return AuthResult.deny();
        }
        String raw = store.get(principal);
        if (raw == null) {
            return AuthResult.notFound();
        }
        StoredCredential credential = StoredCredential.parse(raw);
        return verifyCredential(request.getPassword(), credential)
                ? AuthResult.allow(credential.superuser())
                : AuthResult.deny();
    }

    private String resolvePrincipal(AuthRequest request) {
        if ("clientid".equals(accountType) || "client_id".equals(accountType)) {
            return request.getClientId();
        }
        return request.getUsername();
    }

    private boolean verifyCredential(String rawPassword, StoredCredential credential) {
        if (rawPassword == null) {
            return false;
        }
        String passwordWithSalt = applySalt(rawPassword, credential.salt());
        return switch (passwordHashAlgorithm) {
            // Constant-time throughout: a plain equals short-circuits on the first differing character.
            case "plain" -> PasswordHashes.constantTimeEquals(credential.passwordHash(), passwordWithSalt);
            case "md5" -> PasswordHashes.constantTimeEquals(credential.passwordHash().toLowerCase(Locale.ROOT),
                digestHex("MD5", passwordWithSalt));
            case "sha" -> PasswordHashes.constantTimeEquals(credential.passwordHash().toLowerCase(Locale.ROOT),
                digestHex("SHA-1", passwordWithSalt));
            case "sha256" -> PasswordHashes.constantTimeEquals(credential.passwordHash().toLowerCase(Locale.ROOT),
                digestHex("SHA-256", passwordWithSalt));
            case "sha512" -> PasswordHashes.constantTimeEquals(credential.passwordHash().toLowerCase(Locale.ROOT),
                digestHex("SHA-512", passwordWithSalt));
            case "bcrypt" -> {
                try {
                    yield BCrypt.checkpw(passwordWithSalt, credential.passwordHash());
                } catch (Exception exception) {
                    LOG.log(Level.WARNING, "Verify bcrypt password failed", exception);
                    yield false;
                }
            }
            case "pbkdf2" -> PasswordHashes.constantTimeEquals(credential.passwordHash().toLowerCase(Locale.ROOT),
                pbkdf2Hex(passwordWithSalt, credential.salt(), credential.iterations()));
            default -> false;
        };
    }

    private String applySalt(String rawPassword, String salt) {
        if (salt == null || salt.isBlank() || "disable".equals(saltPosition)) {
            return rawPassword;
        }
        if ("prefix".equals(saltPosition)) {
            return salt + rawPassword;
        }
        if ("suffix".equals(saltPosition)) {
            return rawPassword + salt;
        }
        return rawPassword;
    }

    private static String digestHex(String algorithm, String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return toHex(bytes);
        } catch (Exception exception) {
            throw new IllegalStateException("digest " + algorithm + " failed", exception);
        }
    }

    private static String pbkdf2Hex(String value, String salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(
                    value.toCharArray(),
                    (salt == null ? "" : salt).getBytes(StandardCharsets.UTF_8),
                    Math.max(iterations, 1),
                    256
            );
            SecretKeyFactory secretKeyFactory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return toHex(secretKeyFactory.generateSecret(spec).getEncoded());
        } catch (Exception exception) {
            throw new IllegalStateException("pbkdf2 verify failed", exception);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte aByte : bytes) {
            builder.append(String.format("%02x", aByte));
        }
        return builder.toString();
    }

    private static String normalize(String value, String defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private record StoredCredential(String passwordHash, String salt, int iterations, boolean superuser) {
        private static StoredCredential parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return new StoredCredential("", "", 65536, false);
            }
            String trimmed = raw.trim();
            if (!trimmed.startsWith("{")) {
                return new StoredCredential(trimmed, "", 65536, false);
            }
            return new StoredCredential(
                    extractString(trimmed, "passwordHash"),
                    extractString(trimmed, "salt"),
                    extractInt(trimmed, "iterations", 65536),
                    extractBoolean(trimmed, "superuser", false)
            );
        }

        private static String extractString(String body, String key) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(body);
            if (matcher.find()) {
                return matcher.group(1);
            }
            return "";
        }

        private static int extractInt(String body, String key, int defaultValue) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*(\\d+)").matcher(body);
            if (matcher.find()) {
                try {
                    return Integer.parseInt(matcher.group(1));
                } catch (Exception ignored) {
                    return defaultValue;
                }
            }
            return defaultValue;
        }

        private static boolean extractBoolean(String body, String key, boolean defaultValue) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*(true|false)").matcher(body);
            if (matcher.find()) {
                return Boolean.parseBoolean(matcher.group(1));
            }
            return defaultValue;
        }
    }
}
