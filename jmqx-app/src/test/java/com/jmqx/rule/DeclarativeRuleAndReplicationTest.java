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
import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.store.rocksdb.StorageDurabilityMode;
import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeclarativeRuleAndReplicationTest {

    @TempDir
    Path tempDir;

    @Test
    void declarativeRulesDoNotOverwritePersistedRules() {
        String dbPath = tempDir.resolve("decl-rules").toString();
        String yaml = """
                jmqx:
                  rules:
                    enabled: true
                    definitions:
                      - id: r_existing
                        sql: SELECT clientid FROM "old/topic"
                        enabled: true
                        sinks:
                          - id: s1
                            type: log
                      - id: r_yaml_new
                        sql: SELECT clientid, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp > 50
                        enabled: true
                        sinks:
                          - id: s2
                            type: log
                """;
        List<String> loadedJson = DeclarativeRuleLoader.loadFromInputStream(
                new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))
        );
        assertEquals(2, loadedJson.size());

        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED);
             RuleEngine ruleEngine = new RuleEngine()) {
            RocksDbRuleStore store = new RocksDbRuleStore(engine);
            store.save("r_existing", """
                    {"id":"r_existing","sql":"SELECT clientid FROM \\"persisted/topic\\"","enabled":true,"sinks":[{"id":"sp","type":"log"}]}
                    """);
            AdminApiV2Router router = new AdminApiV2Router(
                    "node-1", "CORE", "127.0.0.1", null, null, null, ruleEngine, null, null, store
            );
            assertEquals(1, router.loadPersistedRules());
            assertEquals(1, router.loadDeclarativeRules(loadedJson));
            assertEquals(2, ruleEngine.listRules().size());

            RuleDefinition existing = ruleEngine.listRules().stream()
                    .filter(r -> "r_existing".equals(r.id()))
                    .findFirst()
                    .orElseThrow();
            assertTrue(existing.sql().contains("persisted/topic"));
        }
    }

    @Test
    void replicatesRuleUpsertAndDeleteThroughCommandApplierAndRejectsBadSql() {
        String dbPath = tempDir.resolve("repl-rules").toString();
        try (UnifiedRocksDbEngine engine = new UnifiedRocksDbEngine(dbPath, StorageDurabilityMode.BALANCED);
             RuleEngine ruleEngine = new RuleEngine()) {
            RocksDbRuleStore store = new RocksDbRuleStore(engine);
            AdminApiV2Router router = new AdminApiV2Router(
                    "node-1", "CORE", "127.0.0.1", null, null, null, ruleEngine, null, null, store
            );
            ClusterMetadataCommandApplier applier = new ClusterMetadataCommandApplier(
                    "node-1",
                    (idx, cmd) -> {
                    },
                    (n, cmd) -> {
                    },
                    (idx, n, cmd) -> {
                    },
                    (n, cmd) -> {
                    },
                    (n, cmd) -> {
                    },
                    (n, cmd) -> {
                    },
                    (n, cmd) -> {
                    },
                    (n, cmd) -> {
                    }
            );
            applier.setAdminRuleCommandHandler((n, cmd) -> {
                if ("upsert".equals(cmd.operation())) {
                    router.applyReplicatedRuleUpsert(cmd.key(), cmd.value());
                } else if ("delete".equals(cmd.operation())) {
                    router.applyReplicatedRuleDelete(cmd.key());
                }
            });

            AtomicInteger replCalls = new AtomicInteger(0);
            router.setRuleReplicationGateway(new AdminApiV2Router.RuleReplicationGateway() {
                @Override
                public void upsertRule(String ruleId, String rawRuleJson) {
                    replCalls.incrementAndGet();
                    applier.apply(10L, new MetadataCommand(
                            ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "upsert", ruleId, rawRuleJson, "node-1"
                    ));
                }

                @Override
                public void deleteRule(String ruleId) {
                    replCalls.incrementAndGet();
                    applier.apply(11L, new MetadataCommand(
                            ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", ruleId, "", "node-1"
                    ));
                }
            });

            // Bad SQL must fail with 400 and NOT call replication gateway
            AtomicInteger status = new AtomicInteger();
            router.tryHandle("POST", "/api/v2/rules",
                    """
                            {"id":"bad","sql":"INVALID SQL SYNTAX","sinks":[]}
                            """,
                    (code, body) -> status.set(code));
            assertEquals(400, status.get());
            assertEquals(0, replCalls.get());

            // Valid SQL replicates and persists
            router.tryHandle("POST", "/api/v2/rules",
                    """
                            {"id":"good_rule","sql":"SELECT clientid FROM \\"a/b\\"","enabled":true,"sinks":[{"id":"s1","type":"log"}]}
                            """,
                    (code, body) -> status.set(code));
            assertEquals(200, status.get());
            assertEquals(1, replCalls.get());
            assertEquals(1, ruleEngine.listRules().size());
            assertTrue(store.loadAll().containsKey("good_rule"));

            // Delete replicates and removes from both RuleEngine and RocksDB
            router.tryHandle("DELETE", "/api/v2/rules/good_rule", "", (code, body) -> status.set(code));
            assertEquals(200, status.get());
            assertEquals(2, replCalls.get());
            assertTrue(ruleEngine.listRules().isEmpty());
            assertTrue(store.loadAll().isEmpty());
        }
    }
}
