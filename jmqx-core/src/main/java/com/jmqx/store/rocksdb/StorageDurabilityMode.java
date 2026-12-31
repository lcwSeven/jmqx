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
