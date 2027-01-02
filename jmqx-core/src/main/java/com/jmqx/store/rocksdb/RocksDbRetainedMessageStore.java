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

import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedMessageStore;
import com.jmqx.store.retained.RetainedOverflowStrategy;
import com.jmqx.store.retained.RetainedStoreMetrics;
import com.jmqx.store.retained.RetainedStoreProperties;
import com.jmqx.store.retained.RetainedTopicIndex;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.Options;
import org.rocksdb.RocksDB;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * RocksDB-backed retained message store implementation.
 * Supports either a shared UnifiedRocksDbEngine (cf_retained column family) or a standalone RocksDB instance;
 * maintains a lightweight in-memory topic prefix trie and bounded hot cache to avoid full scans on wildcard queries, with MQTT 5.0 TTL expiry support.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class RocksDbRetainedMessageStore implements RetainedMessageStore {
    static {
        RocksDB.loadLibrary();
    }

    private static final Logger LOG = Logger.getLogger(RocksDbRetainedMessageStore.class.getName());
    private static final int ESTIMATED_RECORD_OVERHEAD = 96;
    private static final byte RECORD_VERSION_V1 = 1;
    private static final byte RECORD_VERSION_V2 = 2;

    private final RetainedStoreProperties properties;
    private final UnifiedRocksDbEngine unifiedEngine;
    private final ColumnFamilyHandle columnFamily;
    private final boolean ownsDb;
    private final Options options;
    private final RocksDB db;
    private final RetainedTopicIndex topicIndex = new RetainedTopicIndex();

    /**
     * Hot cache layered over RocksDB, using access-order for LRU eviction.
     */
    private final LinkedHashMap<String, RetainedMessage> cache = new LinkedHashMap<>(16, 0.75f, true);
    private final AtomicLong evictedCount = new AtomicLong(0);
    private final AtomicLong rejectedTooLargeCount = new AtomicLong(0);
    private final AtomicLong rejectedCapacityCount = new AtomicLong(0);
    private final AtomicLong updateCount = new AtomicLong(0);
    private long cacheBytes = 0;
    private final AtomicLong persistedEntries = new AtomicLong(0);
    private final AtomicLong persistedBytes = new AtomicLong(0);

    public RocksDbRetainedMessageStore(UnifiedRocksDbEngine engine, RetainedStoreProperties properties) {
        if (engine == null) {
            throw new IllegalArgumentException("unifiedEngine must not be null");
        }
        this.properties = properties == null ? new RetainedStoreProperties() : properties;
        this.unifiedEngine = engine;
        this.columnFamily = engine.cfRetained();
        this.ownsDb = false;
        this.options = null;
        this.db = null;
        initializeStatisticsAndIndex();
        LOG.info(() -> "[RETAINED][ROCKSDB] attached unified cf=cf_retained, entries=" + persistedEntries.get());
    }

    public RocksDbRetainedMessageStore(RetainedStoreProperties properties) {
        this.properties = properties == null ? new RetainedStoreProperties() : properties;
        this.unifiedEngine = null;
        this.columnFamily = null;
        this.ownsDb = true;
        String dbPath = normalizeDbPath(this.properties.getRocksdbPath());
        ensureParentDirectory(dbPath);
        try {
            this.options = new Options().setCreateIfMissing(true);
            this.db = RocksDB.open(options, dbPath);
            initializeStatisticsAndIndex();
            LOG.info(() -> "[RETAINED][ROCKSDB] opened standalone path=" + dbPath + ", entries=" + persistedEntries.get());
        } catch (RocksDBException e) {
            throw new IllegalStateException("open rocksdb retained store failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void saveOrRemove(RetainedMessage message) {
        if (!properties.isRetainedEnabled()) {
            return;
        }
        if (message == null || message.topic() == null || message.topic().isBlank()) {
            return;
        }

        String topic = message.topic();
        byte[] topicKey = topic.getBytes(StandardCharsets.UTF_8);
        updateCount.incrementAndGet();

        try {
            byte[] old = rawGet(topicKey);
            byte[] payload = message.payload() == null ? new byte[0] : message.payload();
            if (payload.length == 0) {
                if (old != null) {
                    rawDelete(topicKey);
                    persistedEntries.decrementAndGet();
                    persistedBytes.addAndGet(-estimatePersistedSize(topic, old));
                }
                topicIndex.remove(topic);
                removeFromCache(topic);
                return;
            }

            long now = System.currentTimeMillis();
            if (message.isExpired(now)) {
                if (old != null) {
                    rawDelete(topicKey);
                    persistedEntries.decrementAndGet();
                    persistedBytes.addAndGet(-estimatePersistedSize(topic, old));
                }
                topicIndex.remove(topic);
                removeFromCache(topic);
                return;
            }

            int maxPayloadBytes = Math.max(properties.getMaxPayloadBytes(), 1);
            if (payload.length > maxPayloadBytes) {
                rejectedTooLargeCount.incrementAndGet();
                LOG.warning("[RETAINED][ROCKSDB] reject too large topic=" + topic
                        + ", payloadBytes=" + payload.length
                        + ", maxPayloadBytes=" + maxPayloadBytes);
                return;
            }

            RetainedMessage stored = new RetainedMessage(
                    topic,
                    payload.clone(),
                    message.qos(),
                    message.retain(),
                    message.expireAtMs()
            );
            byte[] encoded = encode(stored);
            // The caps also bound what is kept on disk, not only the hot cache.
            if (!ensurePersistedCapacity(topic, old == null, estimatePersistedSize(topic, encoded),
                    old == null ? 0L : estimatePersistedSize(topic, old))) {
                rejectedCapacityCount.incrementAndGet();
                LOG.warning("[RETAINED][ROCKSDB] reject: capacity reached topic=" + topic
                        + ", entries=" + persistedEntries.get() + ", bytes=" + persistedBytes.get()
                        + ", strategy=" + properties.getOverflowStrategy());
                return;
            }
            rawPut(topicKey, encoded);

            if (old == null) {
                persistedEntries.incrementAndGet();
            } else {
                persistedBytes.addAndGet(-estimatePersistedSize(topic, old));
            }
            persistedBytes.addAndGet(estimatePersistedSize(topic, encoded));
            topicIndex.add(topic);
            putToCache(stored);
        } catch (RocksDBException e) {
            RocksDbWriteFailures.record("RETAINED", "write", e);
            LOG.log(Level.WARNING, "[RETAINED][ROCKSDB] write failed topic=" + topic + ", error=" + e.getMessage(), e);
        }
    }

    @Override
    public List<RetainedMessage> findByTopicFilter(String topicFilter) {
        List<RetainedMessage> result = new ArrayList<>();
        if (topicFilter == null || topicFilter.isBlank()) {
            return result;
        }
        long now = System.currentTimeMillis();

        if (!containsWildcard(topicFilter)) {
            RetainedMessage msg = loadExact(topicFilter, now);
            if (msg != null) {
                result.add(msg);
            }
            return result;
        }

        List<String> candidateTopics = topicIndex.findMatchingTopics(topicFilter);
        for (String topic : candidateTopics) {
            RetainedMessage msg = loadExact(topic, now);
            if (msg != null) {
                result.add(msg);
            }
        }
        return result;
    }

    private RetainedMessage loadExact(String topic, long now) {
        RetainedMessage cached = getFromCache(topic);
        if (cached != null) {
            if (cached.isExpired(now)) {
                lazyDeleteExpired(topic);
                return null;
            }
            return cached;
        }
        try {
            byte[] raw = rawGet(topic.getBytes(StandardCharsets.UTF_8));
            if (raw == null) {
                topicIndex.remove(topic);
                return null;
            }
            RetainedMessage message = decode(topic, raw);
            if (message.isExpired(now)) {
                lazyDeleteExpired(topic);
                return null;
            }
            putToCache(message);
            return message;
        } catch (RocksDBException e) {
            LOG.log(Level.WARNING, "[RETAINED][ROCKSDB] read failed topic=" + topic + ", error=" + e.getMessage(), e);
            return null;
        } catch (Exception e) {
            LOG.warning("[RETAINED][ROCKSDB] decode failed topic=" + topic + ", error=" + e.getMessage());
            return null;
        }
    }

    private void lazyDeleteExpired(String topic) {
        removeFromCache(topic);
        topicIndex.remove(topic);
        try {
            byte[] topicKey = topic.getBytes(StandardCharsets.UTF_8);
            byte[] old = rawGet(topicKey);
            if (old != null) {
                rawDelete(topicKey);
                persistedEntries.decrementAndGet();
                persistedBytes.addAndGet(-estimatePersistedSize(topic, old));
            }
        } catch (RocksDBException e) {
            LOG.log(Level.FINE, "[RETAINED][ROCKSDB] lazy delete expired failed topic=" + topic, e);
        }
    }

    @Override
    public RetainedStoreMetrics metrics() {
        return new RetainedStoreMetrics(
                (int) Math.max(0, persistedEntries.get()),
                Math.max(0, persistedBytes.get()),
                evictedCount.get(),
                rejectedTooLargeCount.get(),
                rejectedCapacityCount.get(),
                updateCount.get()
        );
    }

    @Override
    public void close() {
        synchronized (cache) {
            cache.clear();
            cacheBytes = 0;
        }
        topicIndex.clear();
        if (ownsDb) {
            db.close();
            options.close();
        }
    }

    private void initializeStatisticsAndIndex() {
        long count = 0;
        long bytes = 0;
        long now = System.currentTimeMillis();
        List<byte[]> expiredKeys = new ArrayList<>();
        try (RocksIterator iterator = rawNewIterator()) {
            for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                byte[] key = iterator.key();
                byte[] value = iterator.value();
                String topic = new String(key, StandardCharsets.UTF_8);
                try {
                    RetainedMessage message = decode(topic, value);
                    if (message.isExpired(now)) {
                        expiredKeys.add(key.clone());
                        continue;
                    }
                } catch (Exception ignored) {
                    // keep counting unreadable entries until overwritten/removed
                }
                topicIndex.add(topic);
                count++;
                bytes += estimatePersistedSize(topic, value);
            }
        }
        for (byte[] expiredKey : expiredKeys) {
            try {
                rawDelete(expiredKey);
            } catch (RocksDBException ignored) {
                // ignore cleanup failure during init
            }
        }
        persistedEntries.set(count);
        persistedBytes.set(bytes);
    }

    private byte[] rawGet(byte[] key) throws RocksDBException {
        return ownsDb ? db.get(key) : unifiedEngine.get(columnFamily, key);
    }

    private void rawPut(byte[] key, byte[] value) throws RocksDBException {
        if (ownsDb) {
            db.put(key, value);
        } else {
            unifiedEngine.put(columnFamily, key, value);
        }
    }

    private void rawDelete(byte[] key) throws RocksDBException {
        if (ownsDb) {
            db.delete(key);
        } else {
            unifiedEngine.delete(columnFamily, key);
        }
    }

    private RocksIterator rawNewIterator() {
        return ownsDb ? db.newIterator() : unifiedEngine.newIterator(columnFamily);
    }

    private void putToCache(RetainedMessage message) {
        synchronized (cache) {
            RetainedMessage existing = cache.remove(message.topic());
            if (existing != null) {
                cacheBytes -= estimateCacheSize(existing);
            }
            long incoming = estimateCacheSize(message);
            if (!ensureCacheCapacity(incoming)) {
                rejectedCapacityCount.incrementAndGet();
                return;
            }
            cache.put(message.topic(), message);
            cacheBytes += incoming;
        }
    }

    private void removeFromCache(String topic) {
        synchronized (cache) {
            RetainedMessage existing = cache.remove(topic);
            if (existing != null) {
                cacheBytes -= estimateCacheSize(existing);
            }
        }
    }

    private RetainedMessage getFromCache(String topic) {
        synchronized (cache) {
            return cache.get(topic);
        }
    }

    private boolean ensureCacheCapacity(long incomingSize) {
        int maxEntries = Math.max(properties.getMaxEntries(), 1);
        long maxBytes = Math.max(properties.getMaxBytes(), 1L);
        if (properties.getOverflowStrategy() == RetainedOverflowStrategy.REJECT_NEW) {
            return cache.size() + 1 <= maxEntries && cacheBytes + incomingSize <= maxBytes;
        }
        while (cache.size() + 1 > maxEntries || cacheBytes + incomingSize > maxBytes) {
            if (!evictOneCacheEntry()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Keeps the persisted set within maxPersistedEntries / maxPersistedBytes. {@code REJECT_NEW} refuses the
     * message; {@code EVICT_LRU} deletes the least recently used retained messages (cache order) from disk
     * until it fits, and refuses when nothing evictable is left.
     */
    private boolean ensurePersistedCapacity(String topic, boolean newTopic, long incomingSize, long replacedSize)
            throws RocksDBException {
        if (!isOverPersistedCapacity(newTopic, incomingSize, replacedSize)) {
            return true;
        }
        if (properties.getOverflowStrategy() == RetainedOverflowStrategy.REJECT_NEW) {
            return false;
        }
        while (isOverPersistedCapacity(newTopic, incomingSize, replacedSize)) {
            if (!evictPersistedEldest(topic)) {
                return false;
            }
        }
        return true;
    }

    private boolean isOverPersistedCapacity(boolean newTopic, long incomingSize, long replacedSize) {
        long maxEntries = properties.getMaxPersistedEntries();
        long maxBytes = properties.getMaxPersistedBytes();
        boolean overEntries = newTopic && maxEntries > 0 && persistedEntries.get() >= maxEntries;
        boolean overBytes = maxBytes > 0 && persistedBytes.get() - replacedSize + incomingSize > maxBytes;
        return overEntries || overBytes;
    }

    /**
     * Deletes the least recently used cached retained message from cache and disk (never the topic being
     * written); once the hot cache is exhausted it falls back to key order on disk. False when nothing else
     * is persisted.
     */
    private boolean evictPersistedEldest(String excludeTopic) throws RocksDBException {
        String victim = null;
        synchronized (cache) {
            for (String cachedTopic : cache.keySet()) {
                if (!cachedTopic.equals(excludeTopic)) {
                    victim = cachedTopic;
                    break;
                }
            }
        }
        if (victim == null) {
            try (RocksIterator iterator = rawNewIterator()) {
                for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                    String topic = new String(iterator.key(), StandardCharsets.UTF_8);
                    if (!topic.equals(excludeTopic)) {
                        victim = topic;
                        break;
                    }
                }
            }
        }
        if (victim == null) {
            return false;
        }
        byte[] victimKey = victim.getBytes(StandardCharsets.UTF_8);
        byte[] old = rawGet(victimKey);
        if (old != null) {
            rawDelete(victimKey);
            persistedEntries.decrementAndGet();
            persistedBytes.addAndGet(-estimatePersistedSize(victim, old));
        }
        removeFromCache(victim);
        topicIndex.remove(victim);
        evictedCount.incrementAndGet();
        return true;
    }

    private boolean evictOneCacheEntry() {
        Iterator<Map.Entry<String, RetainedMessage>> iterator = cache.entrySet().iterator();
        if (!iterator.hasNext()) {
            return false;
        }
        Map.Entry<String, RetainedMessage> eldest = iterator.next();
        iterator.remove();
        cacheBytes -= estimateCacheSize(eldest.getValue());
        evictedCount.incrementAndGet();
        return true;
    }

    private static byte[] encode(RetainedMessage message) {
        byte[] payload = message.payload() == null ? new byte[0] : message.payload();
        ByteBuffer buffer = ByteBuffer.allocate(1 + 4 + 1 + 8 + 4 + payload.length);
        buffer.put(RECORD_VERSION_V2);
        buffer.putInt(message.qos());
        buffer.put((byte) (message.retain() ? 1 : 0));
        buffer.putLong(message.expireAtMs());
        buffer.putInt(payload.length);
        buffer.put(payload);
        return buffer.array();
    }

    private static RetainedMessage decode(String topic, byte[] raw) {
        ByteBuffer buffer = ByteBuffer.wrap(raw);
        byte version = buffer.get();
        if (version == RECORD_VERSION_V1) {
            int qos = buffer.getInt();
            boolean retain = buffer.get() == 1;
            int payloadLength = buffer.getInt();
            byte[] payload = new byte[payloadLength];
            buffer.get(payload);
            return new RetainedMessage(topic, payload, qos, retain, 0L);
        }
        if (version == RECORD_VERSION_V2) {
            int qos = buffer.getInt();
            boolean retain = buffer.get() == 1;
            long expireAtMs = buffer.getLong();
            int payloadLength = buffer.getInt();
            byte[] payload = new byte[payloadLength];
            buffer.get(payload);
            return new RetainedMessage(topic, payload, qos, retain, expireAtMs);
        }
        throw new IllegalStateException("unsupported retained record version: " + version);
    }

    private static boolean containsWildcard(String topicFilter) {
        return topicFilter.indexOf('+') >= 0 || topicFilter.indexOf('#') >= 0;
    }

    private static long estimateCacheSize(RetainedMessage message) {
        long topicBytes = message.topic().getBytes(StandardCharsets.UTF_8).length;
        return topicBytes + (message.payload() == null ? 0 : message.payload().length) + ESTIMATED_RECORD_OVERHEAD;
    }

    private static long estimatePersistedSize(String topic, byte[] encodedValue) {
        long topicBytes = topic.getBytes(StandardCharsets.UTF_8).length;
        return topicBytes + encodedValue.length + ESTIMATED_RECORD_OVERHEAD;
    }

    private static String normalizeDbPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "data/retained-rocksdb";
        }
        return rawPath.trim();
    }

    private static void ensureParentDirectory(String dbPath) {
        Path path = Path.of(dbPath).toAbsolutePath();
        Path parent = path.getParent();
        if (parent == null) {
            return;
        }
        try {
            Files.createDirectories(parent);
        } catch (Exception e) {
            throw new IllegalStateException("create rocksdb parent dir failed: " + parent, e);
        }
    }
}
