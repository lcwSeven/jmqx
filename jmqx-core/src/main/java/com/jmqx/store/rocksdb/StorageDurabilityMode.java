package com.jmqx.store.rocksdb;

import java.util.Locale;

/**
 * RocksDB 持久化耐久性模式。
 */
public enum StorageDurabilityMode {
    /**
     * 每次写入强制 fsync，强一致但吞吐较低。
     */
    STRICT,
    /**
     * 写入 WAL 但不强制每次 fsync，崩溃可容忍极短窗口，兼顾性能与可靠性（默认）。
     */
    BALANCED,
    /**
     * 仅保留必要元数据持久化，QoS1/2 与遗嘱消息走内存优先路径，吞吐最高。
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
