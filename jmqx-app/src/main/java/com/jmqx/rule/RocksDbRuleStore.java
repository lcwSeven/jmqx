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

import com.jmqx.store.rocksdb.UnifiedRocksDbEngine;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistent SQL rule store backed by the {@link UnifiedRocksDbEngine} {@code cf_admin} column family.
 * Key format: {@code rule:<ruleId>}; value is the raw rule JSON definition.
 */
public final class RocksDbRuleStore {
    private static final Logger LOG = Logger.getLogger(RocksDbRuleStore.class.getName());
    public static final String RULE_PREFIX = "rule:";
    private static final byte[] PREFIX_BYTES = RULE_PREFIX.getBytes(StandardCharsets.UTF_8);

    private final UnifiedRocksDbEngine engine;
    private final ColumnFamilyHandle columnFamily;

    public RocksDbRuleStore(UnifiedRocksDbEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("unifiedEngine must not be null");
        }
        this.engine = engine;
        this.columnFamily = engine.cfAdmin();
    }

    public void save(String ruleId, String rawRuleJson) {
        if (ruleId == null || ruleId.isBlank() || rawRuleJson == null || rawRuleJson.isBlank()) {
            return;
        }
        try {
            engine.put(
                    columnFamily,
                    (RULE_PREFIX + ruleId.trim()).getBytes(StandardCharsets.UTF_8),
                    rawRuleJson.getBytes(StandardCharsets.UTF_8)
            );
        } catch (RocksDBException exception) {
            throw new IllegalStateException("save rule failed id=" + ruleId + ": " + exception.getMessage(), exception);
        }
    }

    public void delete(String ruleId) {
        if (ruleId == null || ruleId.isBlank()) {
            return;
        }
        try {
            engine.delete(columnFamily, (RULE_PREFIX + ruleId.trim()).getBytes(StandardCharsets.UTF_8));
        } catch (RocksDBException exception) {
            LOG.log(Level.WARNING, "[RULE][STORE] delete failed id=" + ruleId
                    + ", error=" + exception.getMessage(), exception);
        }
    }

    public Map<String, String> loadAll() {
        Map<String, String> result = new LinkedHashMap<>();
        try (RocksIterator iterator = engine.newIterator(columnFamily)) {
            for (iterator.seek(PREFIX_BYTES); iterator.isValid(); iterator.next()) {
                byte[] keyBytes = iterator.key();
                if (!startsWith(keyBytes, PREFIX_BYTES)) {
                    break;
                }
                String key = new String(keyBytes, StandardCharsets.UTF_8);
                String ruleId = key.substring(RULE_PREFIX.length());
                String json = new String(iterator.value(), StandardCharsets.UTF_8);
                if (!ruleId.isBlank() && !json.isBlank()) {
                    result.put(ruleId, json);
                }
            }
        }
        return result;
    }

    private static boolean startsWith(byte[] value, byte[] prefix) {
        if (value.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (value[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
