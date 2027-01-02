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

package com.jmqx.store.rocksdb;

import java.util.Locale;

/**
 * RocksDB persistence durability mode.
 */
public enum StorageDurabilityMode {
    /**
     * Forces fsync on every write; strong consistency with lower throughput.
     */
    STRICT,
    /**
     * Writes to WAL without forcing fsync on every write; tolerates a very brief crash window while balancing performance and reliability (default).
     */
    BALANCED,
    /**
     * Persists only essential metadata; QoS 1/2 and will messages take a memory-first path for highest throughput.
     */
    MEMORY_FIRST;

    public static StorageDurabilityMode from(String raw, StorageDurabilityMode defaultMode) {
        if (raw == null || raw.isBlank()) {
            return defaultMode == null ? BALANCED : defaultMode;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return switch (normalized) {
            case "STRICT", "SYNC", "FSYNC" -> STRICT;
            case "BALANCED", "ASYNC_WAL", "DEFAULT" -> BALANCED;
            case "MEMORY_FIRST", "MEMORY", "MEM" -> MEMORY_FIRST;
            default -> defaultMode == null ? BALANCED : defaultMode;
        };
    }
}
