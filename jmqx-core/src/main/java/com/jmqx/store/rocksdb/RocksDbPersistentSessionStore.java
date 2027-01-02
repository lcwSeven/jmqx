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

import com.jmqx.router.SubscriptionOptions;
import com.jmqx.store.session.PersistentSessionStore;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.RocksDBException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistent session subscription snapshot store backed by the {@code cf_session} column family of {@link UnifiedRocksDbEngine}.
 * Stores full MQTT 5.0 {@link SubscriptionOptions} (qos / noLocal / retainAsPublished / retainHandling / subscriptionId).
 */
public final class RocksDbPersistentSessionStore implements PersistentSessionStore {
    private static final Logger LOG = Logger.getLogger(RocksDbPersistentSessionStore.class.getName());
    private static final byte RECORD_V1 = 1;
    private static final byte FLAG_NO_LOCAL = 1;
    private static final byte FLAG_RETAIN_AS_PUBLISHED = 2;

    private final UnifiedRocksDbEngine engine;
    private final ColumnFamilyHandle columnFamily;

    public RocksDbPersistentSessionStore(UnifiedRocksDbEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("unifiedEngine must not be null");
        }
        this.engine = engine;
        this.columnFamily = engine.cfSession();
    }

    @Override
    public void save(PersistedSession session) {
        if (session == null || isBlank(session.clientId())) {
            return;
        }
        try {
            engine.put(columnFamily, key(session.clientId()), encode(session));
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("SESSION", "save", exception);
            LOG.log(Level.WARNING, "[SESSION][STORE] save failed clientId=" + session.clientId()
                    + ", error=" + exception.getMessage(), exception);
        }
    }

    @Override
    public Optional<PersistedSession> load(String clientId) {
        if (isBlank(clientId)) {
            return Optional.empty();
        }
        try {
            byte[] raw = engine.get(columnFamily, key(clientId));
            if (raw == null || raw.length == 0) {
                return Optional.empty();
            }
            PersistedSession session = decode(clientId, raw);
            if (session == null) {
                delete(clientId);
                return Optional.empty();
            }
            if (session.isExpired(System.currentTimeMillis())) {
                delete(clientId);
                return Optional.empty();
            }
            return Optional.of(session);
        } catch (RocksDBException exception) {
            LOG.log(Level.WARNING, "[SESSION][STORE] load failed clientId=" + clientId
                    + ", error=" + exception.getMessage(), exception);
            return Optional.empty();
        }
    }

    @Override
    public void delete(String clientId) {
        if (isBlank(clientId)) {
            return;
        }
        try {
            engine.delete(columnFamily, key(clientId));
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("SESSION", "delete", exception);
            LOG.log(Level.WARNING, "[SESSION][STORE] delete failed clientId=" + clientId
                    + ", error=" + exception.getMessage(), exception);
        }
    }

    private static byte[] key(String clientId) {
        return clientId.trim().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] encode(PersistedSession session) {
        Map<String, SubscriptionOptions> subs = session.subscriptions();
        int totalSize = Byte.BYTES + Long.BYTES + Long.BYTES + Integer.BYTES;
        byte[][] encodedFilters = new byte[subs.size()][];
        SubscriptionOptions[] optionsList = new SubscriptionOptions[subs.size()];
        int idx = 0;
        for (Map.Entry<String, SubscriptionOptions> entry : subs.entrySet()) {
            byte[] filterBytes = entry.getKey().getBytes(StandardCharsets.UTF_8);
            encodedFilters[idx] = filterBytes;
            optionsList[idx] = entry.getValue() == null ? SubscriptionOptions.qosOnly(0) : entry.getValue();
            totalSize += Integer.BYTES + filterBytes.length + Byte.BYTES + Byte.BYTES + Byte.BYTES + Integer.BYTES;
            idx++;
        }
        ByteBuffer buffer = ByteBuffer.allocate(totalSize);
        buffer.put(RECORD_V1);
        buffer.putLong(session.sessionExpiryIntervalSeconds());
        buffer.putLong(session.expireAtMs());
        buffer.putInt(idx);
        for (int i = 0; i < idx; i++) {
            byte[] filterBytes = encodedFilters[i];
            SubscriptionOptions opts = optionsList[i];
            byte flags = 0;
            if (opts.noLocal()) {
                flags |= FLAG_NO_LOCAL;
            }
            if (opts.retainAsPublished()) {
                flags |= FLAG_RETAIN_AS_PUBLISHED;
            }
            buffer.putInt(filterBytes.length);
            buffer.put(filterBytes);
            buffer.put((byte) opts.qos());
            buffer.put(flags);
            buffer.put((byte) opts.retainHandling());
            buffer.putInt(opts.subscriptionId());
        }
        return buffer.array();
    }

    private static PersistedSession decode(String clientId, byte[] raw) {
        if (raw.length < Byte.BYTES + Long.BYTES + Long.BYTES + Integer.BYTES) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(raw);
        byte version = buffer.get();
        if (version != RECORD_V1) {
            return null;
        }
        long sessionExpirySeconds = buffer.getLong();
        long expireAtMs = buffer.getLong();
        int subCount = buffer.getInt();
        if (subCount < 0) {
            return null;
        }
        Map<String, SubscriptionOptions> subs = new LinkedHashMap<>(Math.max(16, subCount * 2));
        for (int i = 0; i < subCount; i++) {
            if (buffer.remaining() < Integer.BYTES) {
                return null;
            }
            int filterLen = buffer.getInt();
            if (filterLen < 0 || buffer.remaining() < filterLen + Byte.BYTES + Byte.BYTES + Byte.BYTES + Integer.BYTES) {
                return null;
            }
            byte[] filterBytes = new byte[filterLen];
            buffer.get(filterBytes);
            int qos = buffer.get();
            byte flags = buffer.get();
            int retainHandling = buffer.get();
            int subscriptionId = buffer.getInt();
            String filter = new String(filterBytes, StandardCharsets.UTF_8);
            SubscriptionOptions opts = new SubscriptionOptions(
                    qos,
                    (flags & FLAG_NO_LOCAL) != 0,
                    (flags & FLAG_RETAIN_AS_PUBLISHED) != 0,
                    retainHandling,
                    subscriptionId
            );
            subs.put(filter, opts);
        }
        return new PersistedSession(clientId.trim(), sessionExpirySeconds, expireAtMs, subs);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
