package com.jmqx.store.retained;

import java.util.Locale;

/**
 * Retained store capacity overflow strategy.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public enum RetainedOverflowStrategy {
    // Evict least recently used
    EVICT_LRU,
    // Reject new messages
    REJECT_NEW;

    public static RetainedOverflowStrategy parse(String raw, RetainedOverflowStrategy defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "evict_lru", "evict-lru", "evictlru" -> EVICT_LRU;
            case "reject_new", "reject-new", "rejectnew", "reject" -> REJECT_NEW;
            default -> defaultValue;
        };
    }
}
