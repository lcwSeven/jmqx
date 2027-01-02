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

import org.rocksdb.BlockBasedTableConfig;
import org.rocksdb.BloomFilter;
import org.rocksdb.ColumnFamilyDescriptor;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.ColumnFamilyOptions;
import org.rocksdb.CompressionType;
import org.rocksdb.DBOptions;
import org.rocksdb.LRUCache;
import org.rocksdb.RocksDB;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;
import org.rocksdb.WriteBatch;
import org.rocksdb.WriteBufferManager;
import org.rocksdb.WriteOptions;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Unified single RocksDB storage engine (9 column families sharing Block Cache, Write Buffer Manager, and Bloom Filter).
 * Replaces separate per-store RocksDB instances (Retained / QoS1 / QoS2 / Will / Admin / BuiltInAuth) to eliminate memory and file descriptor fragmentation.
 */
public final class UnifiedRocksDbEngine implements AutoCloseable {
    static {
        RocksDB.loadLibrary();
    }

    private static final Logger LOG = Logger.getLogger(UnifiedRocksDbEngine.class.getName());

    public static final String CF_DEFAULT = "default";
    public static final String CF_RETAINED = "cf_retained";
    public static final String CF_QOS1 = "cf_qos1";
    public static final String CF_QOS2 = "cf_qos2";
    public static final String CF_WILL = "cf_will";
    public static final String CF_MQUEUE = "cf_mqueue";
    public static final String CF_SESSION = "cf_session";
    public static final String CF_ADMIN = "cf_admin";
    public static final String CF_BUILTIN_AUTH = "cf_builtin_auth";

    private static final long DEFAULT_BLOCK_CACHE_BYTES = 64L * 1024L * 1024L;
    private static final long DEFAULT_WRITE_BUFFER_BYTES = 64L * 1024L * 1024L;
    private static final int BLOOM_BITS_PER_KEY = 10;

    private final String dbPath;
    private final StorageDurabilityMode durabilityMode;
    private final LRUCache blockCache;
    private final WriteBufferManager writeBufferManager;
    private final BloomFilter bloomFilter;
    private final ColumnFamilyOptions cfOptions;
    private final DBOptions dbOptions;
    private final WriteOptions writeOptions;
    private final RocksDB db;

    private final ColumnFamilyHandle cfDefault;
    private final ColumnFamilyHandle cfRetained;
    private final ColumnFamilyHandle cfQos1;
    private final ColumnFamilyHandle cfQos2;
    private final ColumnFamilyHandle cfWill;
    private final ColumnFamilyHandle cfMqueue;
    private final ColumnFamilyHandle cfSession;
    private final ColumnFamilyHandle cfAdmin;
    private final ColumnFamilyHandle cfBuiltinAuth;
    private final List<ColumnFamilyHandle> allHandles;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public UnifiedRocksDbEngine(String dbPath, StorageDurabilityMode durabilityMode) {
        this(dbPath, durabilityMode, DEFAULT_BLOCK_CACHE_BYTES, DEFAULT_WRITE_BUFFER_BYTES);
    }

    public UnifiedRocksDbEngine(
            String dbPath,
            StorageDurabilityMode durabilityMode,
            long blockCacheBytes,
            long writeBufferBytes
    ) {
        this.dbPath = normalizeDbPath(dbPath);
        this.durabilityMode = durabilityMode == null ? StorageDurabilityMode.BALANCED : durabilityMode;
        ensureDirectory(this.dbPath);

        long effectiveCacheBytes = Math.max(blockCacheBytes, 4L * 1024L * 1024L);
        long effectiveBufferBytes = Math.max(writeBufferBytes, 4L * 1024L * 1024L);

        this.blockCache = new LRUCache(effectiveCacheBytes);
        this.writeBufferManager = new WriteBufferManager(effectiveBufferBytes, this.blockCache);
        this.bloomFilter = new BloomFilter(BLOOM_BITS_PER_KEY, false);

        BlockBasedTableConfig tableConfig = new BlockBasedTableConfig()
                .setBlockCache(this.blockCache)
                .setFilterPolicy(this.bloomFilter)
                .setCacheIndexAndFilterBlocks(true)
                .setPinL0FilterAndIndexBlocksInCache(true);

        this.cfOptions = new ColumnFamilyOptions()
                .setTableFormatConfig(tableConfig)
                .setCompressionType(CompressionType.LZ4_COMPRESSION)
                .setBottommostCompressionType(CompressionType.LZ4_COMPRESSION)
                .setWriteBufferSize(Math.min(effectiveBufferBytes / 4L, 16L * 1024L * 1024L))
                .setMaxWriteBufferNumber(3);

        this.dbOptions = new DBOptions()
                .setCreateIfMissing(true)
                .setCreateMissingColumnFamilies(true)
                .setWriteBufferManager(this.writeBufferManager)
                .setIncreaseParallelism(Math.max(2, Runtime.getRuntime().availableProcessors() / 2));

        this.writeOptions = new WriteOptions()
                .setSync(this.durabilityMode == StorageDurabilityMode.STRICT);

        List<ColumnFamilyDescriptor> descriptors = List.of(
                new ColumnFamilyDescriptor(RocksDB.DEFAULT_COLUMN_FAMILY, this.cfOptions),
                new ColumnFamilyDescriptor(CF_RETAINED.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_QOS1.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_QOS2.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_WILL.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_MQUEUE.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_SESSION.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_ADMIN.getBytes(StandardCharsets.UTF_8), this.cfOptions),
                new ColumnFamilyDescriptor(CF_BUILTIN_AUTH.getBytes(StandardCharsets.UTF_8), this.cfOptions)
        );
        List<ColumnFamilyHandle> handles = new ArrayList<>(descriptors.size());
        try {
            this.db = RocksDB.open(this.dbOptions, this.dbPath, descriptors, handles);
        } catch (RocksDBException exception) {
            for (ColumnFamilyHandle handle : handles) {
                safeClose(handle);
            }
            safeClose(this.writeOptions);
            safeClose(this.cfOptions);
            safeClose(this.dbOptions);
            safeClose(this.writeBufferManager);
            safeClose(this.bloomFilter);
            safeClose(this.blockCache);
            throw new IllegalStateException("open unified rocksdb failed path=" + this.dbPath + ": " + exception.getMessage(), exception);
        }

        this.allHandles = List.copyOf(handles);
        this.cfDefault = handles.get(0);
        this.cfRetained = handles.get(1);
        this.cfQos1 = handles.get(2);
        this.cfQos2 = handles.get(3);
        this.cfWill = handles.get(4);
        this.cfMqueue = handles.get(5);
        this.cfSession = handles.get(6);
        this.cfAdmin = handles.get(7);
        this.cfBuiltinAuth = handles.get(8);

        LOG.info(() -> "[ROCKSDB][UNIFIED] opened path=" + this.dbPath
                + ", durability=" + this.durabilityMode
                + ", columnFamilies=" + this.allHandles.size()
                + ", blockCacheMB=" + (effectiveCacheBytes / (1024L * 1024L))
                + ", writeBufferMB=" + (effectiveBufferBytes / (1024L * 1024L)));
    }

    public String dbPath() {
        return dbPath;
    }

    public StorageDurabilityMode durabilityMode() {
        return durabilityMode;
    }

    public int columnFamilyCount() {
        return allHandles.size();
    }

    public ColumnFamilyHandle cfDefault() {
        return cfDefault;
    }

    public ColumnFamilyHandle cfRetained() {
        return cfRetained;
    }

    public ColumnFamilyHandle cfQos1() {
        return cfQos1;
    }

    public ColumnFamilyHandle cfQos2() {
        return cfQos2;
    }

    public ColumnFamilyHandle cfWill() {
        return cfWill;
    }

    public ColumnFamilyHandle cfMqueue() {
        return cfMqueue;
    }

    public ColumnFamilyHandle cfSession() {
        return cfSession;
    }

    public ColumnFamilyHandle cfAdmin() {
        return cfAdmin;
    }

    public ColumnFamilyHandle cfBuiltinAuth() {
        return cfBuiltinAuth;
    }

    public void put(ColumnFamilyHandle cf, byte[] key, byte[] value) throws RocksDBException {
        db.put(cf, writeOptions, key, value);
    }

    public byte[] get(ColumnFamilyHandle cf, byte[] key) throws RocksDBException {
        return db.get(cf, key);
    }

    public void delete(ColumnFamilyHandle cf, byte[] key) throws RocksDBException {
        db.delete(cf, writeOptions, key);
    }

    public void write(WriteBatch batch) throws RocksDBException {
        db.write(writeOptions, batch);
    }

    public RocksIterator newIterator(ColumnFamilyHandle cf) {
        return db.newIterator(cf);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        // RocksDB JNI resources must be released strictly in reverse order: CF Handles -> DB -> WriteOptions -> Options -> WriteBufferManager -> Filter -> Cache
        for (int i = allHandles.size() - 1; i >= 0; i--) {
            safeClose(allHandles.get(i));
        }
        safeClose(db);
        safeClose(writeOptions);
        safeClose(cfOptions);
        safeClose(dbOptions);
        safeClose(writeBufferManager);
        safeClose(bloomFilter);
        safeClose(blockCache);
        LOG.info(() -> "[ROCKSDB][UNIFIED] closed path=" + dbPath);
    }

    private static void safeClose(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception ignored) {
            // ignore on shutdown
        }
    }

    private static String normalizeDbPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "data/jmqx-rocksdb";
        }
        return rawPath.trim();
    }

    private static void ensureDirectory(String dbPath) {
        try {
            Files.createDirectories(Path.of(dbPath).toAbsolutePath());
        } catch (Exception exception) {
            throw new IllegalStateException("create unified rocksdb dir failed: " + dbPath, exception);
        }
    }
}
