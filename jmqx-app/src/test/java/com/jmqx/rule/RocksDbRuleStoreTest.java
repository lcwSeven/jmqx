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

package com.jmqx.rule;

import com.jmqx.admin.embedded.AdminApiV2Router;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RocksDbRuleStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsReloadsAndDeletesRulesViaAdminApiV2() {
        String dbPath = tempDir.resolve("rules-admin-cf").toString();
        String ruleJson = """
                {
                  "id": "high_temp_rule",
                  "sql": "SELECT clientid, payload.temp AS temp FROM \\"sensors/+/data\\" WHERE payload.temp > 80",
                  "enabled": true,
                  "sinks": [{"id": "s1", "type": "log"}]
                }
                """;

        // 1. Save rule via POST /api/v2/rules
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED);
             RuleEngine ruleEngine = new RuleEngine()) {
            RocksDbRuleStore store = new RocksDbRuleStore(engine);
            AdminApiV2Router router = new AdminApiV2Router(
                    "node-1", "CORE", "127.0.0.1", null, null, null, ruleEngine, null, null, store
            );
            AtomicInteger status = new AtomicInteger();
            boolean handled = router.tryHandle("POST", "/api/v2/rules", ruleJson, (code, body) -> status.set(code));
            assertTrue(handled);
            assertEquals(200, status.get());
            assertEquals(1, ruleEngine.listRules().size());
        }

        // 2. Reopen RocksDB, reload persisted rules, evaluate, then delete
        try (UnifiedRocksDbEngine reopened = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED);
             RuleEngine ruleEngine = new RuleEngine()) {
            RocksDbRuleStore store = new RocksDbRuleStore(reopened);
            AdminApiV2Router router = new AdminApiV2Router(
                    "node-1", "CORE", "127.0.0.1", null, null, null, ruleEngine, null, null, store
            );
            assertEquals(1, router.loadPersistedRules());
            assertEquals(1, ruleEngine.listRules().size());

            ruleEngine.onPublish(new RuleMessage(
                    "c1", "u1", "sensors/room1/data", "{\"temp\":95}".getBytes(StandardCharsets.UTF_8), 1, false, System.currentTimeMillis(), Map.of()
            ));
            assertEquals(1L, ruleEngine.metrics("high_temp_rule").matched());

            AtomicInteger status = new AtomicInteger();
            boolean handled = router.tryHandle("DELETE", "/api/v2/rules/high_temp_rule", "", (code, body) -> status.set(code));
            assertTrue(handled);
            assertEquals(200, status.get());
            assertTrue(ruleEngine.listRules().isEmpty());
        }

        // 3. Reopen again and verify deletion persisted
        try (UnifiedRocksDbEngine reopened = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED)) {
            RocksDbRuleStore store = new RocksDbRuleStore(reopened);
            assertTrue(store.loadAll().isEmpty());
        }
    }
}
