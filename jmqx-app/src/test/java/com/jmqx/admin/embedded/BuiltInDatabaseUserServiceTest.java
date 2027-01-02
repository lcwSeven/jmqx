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

import com.jmqx.auth.BuiltInUserStore;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuiltInDatabaseUserServiceTest {

    @Test
    void shouldEncodeAllAlgorithmsImportListAndDeleteUsers() {
        InMemoryBuiltInUserStore store = new InMemoryBuiltInUserStore();
        BuiltInDatabaseUserService service = new BuiltInDatabaseUserService(store);

        for (String alg : List.of("plain", "md5", "sha", "sha256", "sha512", "bcrypt", "pbkdf2")) {
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig cfg =
                new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig("username", alg, "prefix");
            String encoded = service.encodeUserCredential(cfg, "pass-" + alg, "pbkdf2".equals(alg));
            service.upsertEncodedUser("user-" + alg, encoded);
        }

        EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig suffixCfg =
            new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig("username", "sha256", "suffix");
        service.upsertUser(suffixCfg, "alice", "secret", true);

        EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig noSaltCfg =
            new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig("username", "md5", "disable");
        service.upsertUser(noSaltCfg, "nosalt", "secret", false);

        int imported = service.importUsers(suffixCfg, List.of(
            new BuiltInDatabaseUserService.UserInput("bob", "pw", false),
            new BuiltInDatabaseUserService.UserInput("", "ignored", false),
            new BuiltInDatabaseUserService.UserInput("carol", "", false)
        ));
        assertEquals(1, imported);

        List<BuiltInDatabaseUserService.UserRecord> users = service.listUsers();
        assertEquals(10, users.size());
        BuiltInDatabaseUserService.UserRecord alice = users.stream()
            .filter(u -> "alice".equals(u.userId())).findFirst().orElseThrow();
        assertTrue(alice.salted());
        assertTrue(alice.superuser());
        BuiltInDatabaseUserService.UserRecord nosalt = users.stream()
            .filter(u -> "nosalt".equals(u.userId())).findFirst().orElseThrow();
        assertFalse(nosalt.salted());

        service.deleteUser("bob");
        service.deleteUser(" ");
        assertEquals(9, service.listUsers().size());

        service.deleteAllUsers();
        assertTrue(service.listUsers().isEmpty());

        assertThrows(IllegalArgumentException.class, () -> new BuiltInDatabaseUserService(null));
        assertThrows(IllegalArgumentException.class, () -> service.upsertUser(suffixCfg, "", "pw", false));
        assertThrows(IllegalArgumentException.class, () -> service.upsertUser(suffixCfg, "u1", "", false));
        assertThrows(IllegalArgumentException.class, () -> service.encodeUserCredential(suffixCfg, "", false));
        assertThrows(IllegalArgumentException.class, () -> service.upsertEncodedUser("", "{}"));
        assertThrows(IllegalArgumentException.class, () -> service.upsertEncodedUser("u1", ""));
        EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig badAlg =
            new EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig("username", "unknown-alg", "suffix");
        assertThrows(IllegalArgumentException.class, () -> service.encodeUserCredential(badAlg, "pw", false));
    }

    private static final class InMemoryBuiltInUserStore implements BuiltInUserStore {
        private final Map<String, String> data = new LinkedHashMap<>();

        @Override
        public String get(String principal) {
            return data.get(principal);
        }

        @Override
        public Map<String, String> listAll() {
            return new LinkedHashMap<>(data);
        }

        @Override
        public void put(String principal, String encodedCredential) {
            data.put(principal, encodedCredential);
        }

        @Override
        public void delete(String principal) {
            data.remove(principal);
        }

        @Override
        public void deleteAll() {
            data.clear();
        }
    }
}
