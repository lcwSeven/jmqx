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

import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stored-password formats accepted from external tables (JDBC / Redis). */
class PasswordHashesTest {

    @Test
    void shouldAcceptPlainTextInConstantTime() {
        assertTrue(PasswordHashes.verify("secret", "secret"));
        assertFalse(PasswordHashes.verify("secret", "Secret"));
        assertFalse(PasswordHashes.verify("secret", "secre"));
        assertFalse(PasswordHashes.verify(null, "secret"));
        assertFalse(PasswordHashes.verify("secret", null));
        // A dollar sign alone does not make a format of ours.
        assertTrue(PasswordHashes.verify("abc$def", "abc$def"));
        assertTrue(PasswordHashes.verify("pa$$", "pa$$"));
    }

    @Test
    void shouldVerifyPbkdf2Sha256Rows() {
        String stored = PasswordHashes.pbkdf2StorageFormat("secret", "c2FsdA==", 1000);
        assertTrue(stored.startsWith("pbkdf2-sha256$1000$c2FsdA==$"), stored);
        assertTrue(PasswordHashes.verify("secret", stored));
        assertFalse(PasswordHashes.verify("Secret", stored));
        // A row is only valid for its own salt and iteration count: the same hash under a changed
        // salt or count no longer matches.
        assertFalse(PasswordHashes.verify("secret", stored.replace("$c2FsdA==$", "$other$")));
        assertFalse(PasswordHashes.verify("secret", stored.replace("$1000$", "$1001$")));
        assertTrue(PasswordHashes.verify("secret", PasswordHashes.pbkdf2StorageFormat("secret", "other", 1000)));
        // The hex digest is matched case-insensitively (algorithm and salt are not touched).
        int digestStart = stored.lastIndexOf('$') + 1;
        assertTrue(PasswordHashes.verify("secret",
            stored.substring(0, digestStart) + stored.substring(digestStart).toUpperCase(java.util.Locale.ROOT)));
    }

    @Test
    void shouldVerifySaltedDigestRowsAndBcrypt() throws Exception {
        String salted = "sha256$salt$" + hex("SHA-256", "saltsecret");
        assertTrue(PasswordHashes.verify("secret", salted));
        assertFalse(PasswordHashes.verify("secret0", salted));
        assertTrue(PasswordHashes.verify("secret", "sha512$salt$" + hex("SHA-512", "saltsecret")));
        assertTrue(PasswordHashes.verify("secret", "sha1$salt$" + hex("SHA-1", "saltsecret")));
        assertTrue(PasswordHashes.verify("secret", BCrypt.hashpw("secret", BCrypt.gensalt(4))));
        assertFalse(PasswordHashes.verify("secret0", BCrypt.hashpw("secret", BCrypt.gensalt(4))));
    }

    @Test
    void shouldRefuseMalformedRowsInsteadOfThrowing() {
        assertFalse(PasswordHashes.verify("secret", "pbkdf2-sha256$many$salt$abc"));
        assertFalse(PasswordHashes.verify("secret", "pbkdf2-sha256$0$salt$abc"));
        assertFalse(PasswordHashes.verify("secret", "pbkdf2-sha256$1000$salt"));
        assertFalse(PasswordHashes.verify("secret", "pbkdf2-sha256$1000$salt$"));
        assertFalse(PasswordHashes.verify("secret", "sha256$only-one-part"));
        assertFalse(PasswordHashes.verify("secret", "sha256$salt$"));
        assertFalse(PasswordHashes.verify("secret", "$2a$not-a-real-bcrypt-hash"));
        assertThrows(IllegalArgumentException.class, () -> PasswordHashes.pbkdf2StorageFormat("secret", "", 1000));
        assertThrows(IllegalArgumentException.class, () -> PasswordHashes.pbkdf2StorageFormat("secret", "salt", 0));
    }

    private static String hex(String algorithm, String value) throws Exception {
        byte[] digest = MessageDigest.getInstance(algorithm).digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder();
        for (byte b : digest) {
            builder.append(String.format("%02x", b));
        }
        assertEquals(digest.length * 2, builder.length());
        return builder.toString();
    }
}
