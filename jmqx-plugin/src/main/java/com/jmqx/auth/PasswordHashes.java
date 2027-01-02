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

import org.mindrot.jbcrypt.BCrypt;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Verification of passwords stored outside the broker's own user store (JDBC and Redis tables).
 *
 * <p>A stored value is matched by its shape, so a table can move from plain text to hashes row by
 * row without a configuration flag:</p>
 *
 * <ul>
 *   <li>{@code pbkdf2-sha256$<iterations>$<salt>$<hex>} — PBKDF2-HMAC-SHA256, 256-bit, the recommended format</li>
 *   <li>{@code sha256$<salt>$<hex>}, {@code sha512$<salt>$<hex>}, {@code sha1$<salt>$<hex>} — salted digests
 *       for tables shared with systems that already use them</li>
 *   <li>{@code $2a$…}, {@code $2b$…}, {@code $2y$…} — bcrypt</li>
 *   <li>anything else — plain text, compared in constant time</li>
 * </ul>
 *
 * @author liucaiwen
 */
public final class PasswordHashes {
    private static final int PBKDF2_KEY_BITS = 256;
    private static final int MAX_ITERATIONS = 10_000_000;

    private PasswordHashes() {
    }

    public static boolean verify(String rawPassword, String stored) {
        if (rawPassword == null || stored == null) {
            return false;
        }
        try {
            if (stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$")) {
                return BCrypt.checkpw(rawPassword, stored);
            }
            int algorithmEnd = stored.indexOf('$');
            if (algorithmEnd < 0) {
                return constantTimeEquals(stored, rawPassword);
            }
            String algorithm = stored.substring(0, algorithmEnd);
            String[] parts = stored.split("\\$", -1);
            switch (algorithm) {
                case "pbkdf2-sha256" -> {
                    if (parts.length < 4) {
                        return false;
                    }
                    int iterations = parseIterations(parts[1]);
                    if (iterations <= 0 || parts[3].isBlank()) {
                        return false;
                    }
                    return constantTimeEquals(parts[3].toLowerCase(java.util.Locale.ROOT),
                        pbkdf2Hex(rawPassword, parts[2], iterations));
                }
                case "sha256", "sha512", "sha1" -> {
                    if (parts.length < 3 || parts[2].isBlank()) {
                        return false;
                    }
                    return constantTimeEquals(parts[2].toLowerCase(java.util.Locale.ROOT),
                        digestHex("SHA-" + algorithm.substring(3), parts[1] + rawPassword));
                }
                default -> {
                    // Not a format of ours: treat the whole value as plain text.
                    return constantTimeEquals(stored, rawPassword);
                }
            }
        } catch (Exception malformedOrUnsupported) {
            return false;
        }
    }

    /** {@code pbkdf2-sha256$<iterations>$<salt>$<hex>} for a new or migrated row. */
    public static String pbkdf2StorageFormat(String rawPassword, String salt, int iterations) {
        int safeIterations = parseIterations(Integer.toString(iterations));
        if (safeIterations <= 0 || salt == null || salt.isBlank()) {
            throw new IllegalArgumentException("pbkdf2 needs a salt and a positive iteration count");
        }
        return "pbkdf2-sha256$" + safeIterations + "$" + salt + "$" + pbkdf2Hex(rawPassword, salt, safeIterations);
    }

    public static String pbkdf2Hex(String rawPassword, String salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(
                (rawPassword == null ? "" : rawPassword).toCharArray(),
                (salt == null ? "" : salt).getBytes(StandardCharsets.UTF_8),
                Math.max(1, Math.min(iterations, MAX_ITERATIONS)),
                PBKDF2_KEY_BITS
            );
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return toHex(factory.generateSecret(spec).getEncoded());
        } catch (Exception exception) {
            throw new IllegalStateException("pbkdf2 hash failed", exception);
        }
    }

    /** Length-independent comparison: every candidate takes the same time whatever the stored value is. */
    public static boolean constantTimeEquals(String expected, String provided) {
        String actual = provided == null ? "" : provided;
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static int parseIterations(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 9) {
            return -1;
        }
        for (int i = 0; i < raw.length(); i++) {
            if (!Character.isDigit(raw.charAt(i))) {
                return -1;
            }
        }
        return Integer.parseInt(raw);
    }

    private static String digestHex(String algorithm, String value) throws NoSuchAlgorithmException {
        return toHex(MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
        }
        return builder.toString();
    }
}
