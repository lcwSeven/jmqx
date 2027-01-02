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

import com.jmqx.broker.core.WillMessage;
import com.jmqx.store.will.WillMessageStore;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.Options;
import org.rocksdb.RocksDB;
import org.rocksdb.RocksDBException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * RocksDB-backed persistent will message store.
 * Supports either a shared UnifiedRocksDbEngine (cf_will column family) or a standalone RocksDB instance, compatible with v1/v2 record formats (including MQTT 5.0 willDelay/messageExpiry).
 *
 * @author liucaiwen
 * @date 2026/4/13
 */
public class RocksDbWillMessageStore implements WillMessageStore {
    static {
        RocksDB.loadLibrary();
    }

    private static final Logger LOG = Logger.getLogger(RocksDbWillMessageStore.class.getName());
    private static final byte RECORD_V1 = 1;
    private static final byte RECORD_V2 = 2;

    private final UnifiedRocksDbEngine unifiedEngine;
    private final ColumnFamilyHandle columnFamily;
    private final boolean ownsDb;
    private final Options options;
    private final RocksDB db;

    public RocksDbWillMessageStore(UnifiedRocksDbEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("unifiedEngine must not be null");
        }
        this.unifiedEngine = engine;
        this.columnFamily = engine.cfWill();
        this.ownsDb = false;
        this.options = null;
        this.db = null;
    }

    public RocksDbWillMessageStore(String dbPath) {
        this.unifiedEngine = null;
        this.columnFamily = null;
        this.ownsDb = true;
        String path = normalizePath(dbPath);
        ensureParentDirectory(path);
        try {
            this.options = new Options().setCreateIfMissing(true);
            this.db = RocksDB.open(options, path);
        } catch (RocksDBException exception) {
            throw new IllegalStateException("open will-message rocksdb failed: " + exception.getMessage(), exception);
        }
    }

    @Override
    public void save(String clientId, WillMessage willMessage) {
        if (isBlank(clientId) || willMessage == null || isBlank(willMessage.topic())) {
            return;
        }
        try {
            byte[] k = key(clientId);
            byte[] v = encode(willMessage);
            if (ownsDb) {
                db.put(k, v);
            } else {
                unifiedEngine.put(columnFamily, k, v);
            }
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("WILL", "save", exception);
            LOG.log(Level.WARNING, "[WILL][STORE] save failed clientId=" + clientId
                + ", error=" + exception.getMessage(), exception);
        }
    }

    @Override
    public Optional<WillMessage> get(String clientId) {
        if (isBlank(clientId)) {
            return Optional.empty();
        }
        try {
            byte[] raw = ownsDb ? db.get(key(clientId)) : unifiedEngine.get(columnFamily, key(clientId));
            return Optional.ofNullable(decode(raw));
        } catch (RocksDBException exception) {
            LOG.log(Level.WARNING, "[WILL][STORE] get failed clientId=" + clientId
                + ", error=" + exception.getMessage(), exception);
            return Optional.empty();
        }
    }

    @Override
    public void remove(String clientId) {
        if (isBlank(clientId)) {
            return;
        }
        try {
            if (ownsDb) {
                db.delete(key(clientId));
            } else {
                unifiedEngine.delete(columnFamily, key(clientId));
            }
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("WILL", "remove", exception);
            LOG.log(Level.WARNING, "[WILL][STORE] remove failed clientId=" + clientId
                + ", error=" + exception.getMessage(), exception);
        }
    }

    @Override
    public void close() {
        if (ownsDb) {
            db.close();
            options.close();
        }
    }

    private static byte[] key(String clientId) {
        return clientId.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] encode(WillMessage willMessage) {
        byte[] topicBytes = willMessage.topic().getBytes(StandardCharsets.UTF_8);
        byte[] payloadBytes = willMessage.payload() == null ? new byte[0] : willMessage.payload();
        ByteBuffer buffer = ByteBuffer.allocate(1 + 1 + 1 + 8 + 8 + 4 + topicBytes.length + 4 + payloadBytes.length);
        buffer.put(RECORD_V2);
        buffer.put((byte) willMessage.qos());
        buffer.put((byte) (willMessage.retain() ? 1 : 0));
        buffer.putLong(Math.max(0L, willMessage.willDelayIntervalSeconds()));
        buffer.putLong(Math.max(0L, willMessage.messageExpiryIntervalSeconds()));
        buffer.putInt(topicBytes.length);
        buffer.put(topicBytes);
        buffer.putInt(payloadBytes.length);
        buffer.put(payloadBytes);
        return buffer.array();
    }

    private static WillMessage decode(byte[] raw) {
        if (raw == null || raw.length < 1) {
            return null;
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            byte version = buffer.get();
            if (version != RECORD_V1 && version != RECORD_V2) {
                return null;
            }
            int qos = Byte.toUnsignedInt(buffer.get());
            boolean retain = buffer.get() == 1;
            long willDelay = version == RECORD_V2 ? buffer.getLong() : 0L;
            long messageExpiry = version == RECORD_V2 ? buffer.getLong() : 0L;
            int topicLength = buffer.getInt();
            if (topicLength < 0 || topicLength > buffer.remaining()) {
                return null;
            }
            byte[] topicBytes = new byte[topicLength];
            buffer.get(topicBytes);
            int payloadLength = buffer.getInt();
            if (payloadLength < 0 || payloadLength > buffer.remaining()) {
                return null;
            }
            byte[] payloadBytes = new byte[payloadLength];
            buffer.get(payloadBytes);
            return new WillMessage(
                new String(topicBytes, StandardCharsets.UTF_8),
                payloadBytes,
                qos,
                retain,
                willDelay,
                messageExpiry
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return "data/will-rocksdb";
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
        } catch (Exception exception) {
            throw new IllegalStateException("create will rocksdb parent dir failed: " + parent, exception);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
