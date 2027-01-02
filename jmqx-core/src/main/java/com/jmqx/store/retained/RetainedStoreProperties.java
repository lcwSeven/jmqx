package com.jmqx.store.retained;

/**
 * Retained store configuration properties.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class RetainedStoreProperties {
    // Whether retained messages are enabled (default: true)
    private boolean retainedEnabled = true;
    // Storage path (default: data/retained-rocksdb)
    private String rocksdbPath = "data/retained-rocksdb";
    // Maximum number of retained messages (default: 100_000)
    private int maxEntries = 100_000;
    // Maximum total retained message bytes (default: 2M)
    private long maxBytes = 2 * 1024 * 1024;
    // Maximum retained message payload bytes (default: 1M)
    private int maxPayloadBytes = 1024 * 1024;
    // Overflow strategy (default: EVICT_LRU)
    private RetainedOverflowStrategy overflowStrategy = RetainedOverflowStrategy.EVICT_LRU;
    /** Caps of what is kept in RocksDB (the maxEntries/maxBytes above only bound the hot cache). */
    private long maxPersistedEntries = 1_000_000L;
    private long maxPersistedBytes = 1024L * 1024 * 1024;

    public String getRocksdbPath() {
        return rocksdbPath;
    }

    public void setRocksdbPath(String rocksdbPath) {
        this.rocksdbPath = rocksdbPath;
    }

    public int getMaxEntries() {
        return maxEntries;
    }

    public void setMaxEntries(int maxEntries) {
        this.maxEntries = maxEntries;
    }

    public long getMaxBytes() {
        return maxBytes;
    }

    public void setMaxBytes(long maxBytes) {
        this.maxBytes = maxBytes;
    }

    public int getMaxPayloadBytes() {
        return maxPayloadBytes;
    }

    public void setMaxPayloadBytes(int maxPayloadBytes) {
        this.maxPayloadBytes = maxPayloadBytes;
    }

    public RetainedOverflowStrategy getOverflowStrategy() {
        return overflowStrategy;
    }

    public void setOverflowStrategy(RetainedOverflowStrategy overflowStrategy) {
        this.overflowStrategy = overflowStrategy;
    }

    public boolean isRetainedEnabled() {
        return retainedEnabled;
    }

    public void setRetainedEnabled(boolean retainedEnabled) {
        this.retainedEnabled = retainedEnabled;
    }

    public long getMaxPersistedEntries() {
        return maxPersistedEntries;
    }

    public void setMaxPersistedEntries(long maxPersistedEntries) {
        this.maxPersistedEntries = maxPersistedEntries;
    }

    public long getMaxPersistedBytes() {
        return maxPersistedBytes;
    }

    public void setMaxPersistedBytes(long maxPersistedBytes) {
        this.maxPersistedBytes = maxPersistedBytes;
    }
}

