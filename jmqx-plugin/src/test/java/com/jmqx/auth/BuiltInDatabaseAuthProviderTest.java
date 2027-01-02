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

import com.jmqx.protocol.AuthDecision;
import com.jmqx.protocol.AuthResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuiltInDatabaseAuthProviderTest {
    @TempDir
    Path tempDir;

    @Test
    void shouldUsePersistentHandleAndFastPathForSha256AndDeferForBcrypt() throws Exception {
        Path dbPath = tempDir.resolve("builtin-auth");
        try {
            BuiltInUserStore store = BuiltInUserStoreRegistry.getOrOpen(dbPath.toString());
            String hash = sha256("secret");
            store.put("alice", "{\"passwordHash\":\"" + hash + "\",\"salt\":\"\",\"iterations\":65536,\"superuser\":true}");

            BuiltInDatabaseAuthProvider shaProvider = new BuiltInDatabaseAuthProvider(store, "username", "sha256", "disable");

            AuthResult fastAllow = shaProvider.tryAuthenticateFast(new AuthRequest("c1", "alice", "secret"));
            assertNotNull(fastAllow);
            assertEquals(AuthDecision.ALLOW, fastAllow.decision());
            assertTrue(fastAllow.superuser());

            AuthResult fastDeny = shaProvider.tryAuthenticateFast(new AuthRequest("c1", "alice", "wrong"));
            assertNotNull(fastDeny);
            assertEquals(AuthDecision.DENY, fastDeny.decision());

            AuthResult notFound = shaProvider.tryAuthenticateFast(new AuthRequest("c1", "bob", "secret"));
            assertNotNull(notFound);
            assertEquals(AuthDecision.NOT_FOUND, notFound.decision());

            // Slow hash must return null on fast path to avoid blocking EventLoop
            BuiltInDatabaseAuthProvider bcryptProvider = new BuiltInDatabaseAuthProvider(store, "username", "bcrypt", "disable");
            assertNull(bcryptProvider.tryAuthenticateFast(new AuthRequest("c1", "alice", "secret")));
        } finally {
            BuiltInUserStoreRegistry.unregister(dbPath.toString());
        }
    }

    private static String sha256(String value) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            builder.append(String.format("%02x", b));
        }
        return builder.toString();
    }
}
