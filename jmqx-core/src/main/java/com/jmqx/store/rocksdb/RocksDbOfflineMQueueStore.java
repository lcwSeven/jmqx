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

import com.jmqx.session.QueuedPublish;
import com.jmqx.store.codec.MqttPropertiesCodec;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import io.netty.handler.codec.mqtt.MqttProperties;
import org.rocksdb.ColumnFamilyHandle;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;
import org.rocksdb.WriteBatch;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistent offline session MQueue store backed by the {@code cf_mqueue} column family of {@link UnifiedRocksDbEngine}.
 * Key format: {@code UTF-8(clientId) + 0x00 + 8-byte big-endian seq}, scanned in order by client prefix.
 */
public final class RocksDbOfflineMQueueStore implements OfflineMQueueStore {
    private static final Logger LOG = Logger.getLogger(RocksDbOfflineMQueueStore.class.getName());
    private static final byte RECORD_V1 = 1;
    /** V2 appends the MQTT 5 properties of the message. */
    private static final byte RECORD_V2 = 2;
    private static final byte KEY_SEPARATOR = 0;

    private final UnifiedRocksDbEngine engine;
    private final ColumnFamilyHandle columnFamily;
    private final AtomicLong seqGenerator = new AtomicLong(Math.max(1L, System.currentTimeMillis() << 20));

    public RocksDbOfflineMQueueStore(UnifiedRocksDbEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("unifiedEngine must not be null");
        }
        this.engine = engine;
        this.columnFamily = engine.cfMqueue();
    }

    @Override
    public long append(String clientId, QueuedPublish publish) {
        if (isBlank(clientId) || publish == null || isBlank(publish.topic())) {
            return 0L;
        }
        long seq = seqGenerator.incrementAndGet();
        try {
            engine.put(columnFamily, buildKey(clientId, seq), encode(publish));
            return seq;
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("MQUEUE", "append", exception);
            LOG.log(Level.WARNING, "[MQUEUE][STORE] append failed clientId=" + clientId
                    + ", error=" + exception.getMessage(), exception);
            return 0L;
        }
    }

    @Override
    public List<StoredQueuedPublish> loadAll(String clientId) {
        if (isBlank(clientId)) {
            return List.of();
        }
        byte[] prefix = buildPrefix(clientId);
        long nowMs = System.currentTimeMillis();
        List<StoredQueuedPublish> result = new ArrayList<>();
        List<byte[]> expiredKeys = new ArrayList<>();
        try (RocksIterator iterator = engine.newIterator(columnFamily)) {
            for (iterator.seek(prefix); iterator.isValid(); iterator.next()) {
                byte[] key = iterator.key();
                if (!startsWith(key, prefix)) {
                    break;
                }
                if (key.length != prefix.length + Long.BYTES) {
                    expiredKeys.add(Arrays.copyOf(key, key.length));
                    continue;
                }
                long seq = ByteBuffer.wrap(key, prefix.length, Long.BYTES).getLong();
                QueuedPublish publish = decode(iterator.value());
                if (publish == null || publish.isExpired(nowMs)) {
                    expiredKeys.add(Arrays.copyOf(key, key.length));
                    continue;
                }
                result.add(new StoredQueuedPublish(seq, publish.withStorageSeq(seq)));
            }
        }
        if (!expiredKeys.isEmpty()) {
            try (WriteBatch batch = new WriteBatch()) {
                for (byte[] key : expiredKeys) {
                    batch.delete(columnFamily, key);
                }
                engine.write(batch);
            } catch (RocksDBException exception) {
                RocksDbWriteFailures.record("MQUEUE", "cleanup", exception);
                LOG.log(Level.WARNING, "[MQUEUE][STORE] cleanup expired failed clientId=" + clientId
                        + ", error=" + exception.getMessage(), exception);
            }
        }
        return result;
    }

    @Override
    public void delete(String clientId, long seq) {
        if (isBlank(clientId) || seq <= 0L) {
            return;
        }
        try {
            engine.delete(columnFamily, buildKey(clientId, seq));
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("MQUEUE", "delete", exception);
            LOG.log(Level.WARNING, "[MQUEUE][STORE] delete failed clientId=" + clientId
                    + ", seq=" + seq + ", error=" + exception.getMessage(), exception);
        }
    }

    @Override
    public void removeClient(String clientId) {
        if (isBlank(clientId)) {
            return;
        }
        byte[] prefix = buildPrefix(clientId);
        List<byte[]> keysToDelete = new ArrayList<>();
        try (RocksIterator iterator = engine.newIterator(columnFamily)) {
            for (iterator.seek(prefix); iterator.isValid(); iterator.next()) {
                byte[] key = iterator.key();
                if (!startsWith(key, prefix)) {
                    break;
                }
                keysToDelete.add(Arrays.copyOf(key, key.length));
            }
        }
        if (keysToDelete.isEmpty()) {
            return;
        }
        try (WriteBatch batch = new WriteBatch()) {
            for (byte[] key : keysToDelete) {
                batch.delete(columnFamily, key);
            }
            engine.write(batch);
        } catch (RocksDBException exception) {
            RocksDbWriteFailures.record("MQUEUE", "removeClient", exception);
            LOG.log(Level.WARNING, "[MQUEUE][STORE] removeClient failed clientId=" + clientId
                    + ", error=" + exception.getMessage(), exception);
        }
    }

    private static byte[] buildPrefix(String clientId) {
        byte[] clientBytes = clientId.getBytes(StandardCharsets.UTF_8);
        byte[] prefix = new byte[clientBytes.length + 1];
        System.arraycopy(clientBytes, 0, prefix, 0, clientBytes.length);
        prefix[clientBytes.length] = KEY_SEPARATOR;
        return prefix;
    }

    private static byte[] buildKey(String clientId, long seq) {
        byte[] clientBytes = clientId.getBytes(StandardCharsets.UTF_8);
        ByteBuffer buffer = ByteBuffer.allocate(clientBytes.length + 1 + Long.BYTES);
        buffer.put(clientBytes);
        buffer.put(KEY_SEPARATOR);
        buffer.putLong(seq);
        return buffer.array();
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

    private static byte[] encode(QueuedPublish publish) {
        byte[] topicBytes = publish.topic().getBytes(StandardCharsets.UTF_8);
        byte[] payloadBytes = publish.payload() == null ? new byte[0] : publish.payload();
        int totalSize = Byte.BYTES
                + Integer.BYTES + topicBytes.length
                + Integer.BYTES + payloadBytes.length
                + Byte.BYTES
                + Byte.BYTES
                + Long.BYTES
                + Integer.BYTES
                + Integer.BYTES;
        byte[] properties = MqttPropertiesCodec.encode(publish.properties());
        if (properties != null) {
            totalSize += properties.length;
        }
        ByteBuffer buffer = ByteBuffer.allocate(totalSize);
        buffer.put(properties == null ? RECORD_V1 : RECORD_V2);
        buffer.putInt(topicBytes.length);
        buffer.put(topicBytes);
        buffer.putInt(payloadBytes.length);
        buffer.put(payloadBytes);
        buffer.put((byte) publish.qos());
        buffer.put((byte) (publish.retain() ? 1 : 0));
        buffer.putLong(publish.expireAtMs());
        buffer.putInt(publish.subscriptionId());
        if (properties != null) {
            buffer.putInt(properties.length);
            buffer.put(properties);
        }
        return buffer.array();
    }

    private static QueuedPublish decode(byte[] raw) {
        if (raw == null || raw.length < 1 + Integer.BYTES) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(raw);
        byte version = buffer.get();
        if (version != RECORD_V1 && version != RECORD_V2) {
            return null;
        }
        int topicLen = buffer.getInt();
        if (topicLen < 0 || buffer.remaining() < topicLen + Integer.BYTES) {
            return null;
        }
        byte[] topicBytes = new byte[topicLen];
        buffer.get(topicBytes);
        int payloadLen = buffer.getInt();
        if (payloadLen < 0 || buffer.remaining() < payloadLen + Byte.BYTES + Byte.BYTES + Long.BYTES + Integer.BYTES) {
            return null;
        }
        byte[] payloadBytes = new byte[payloadLen];
        buffer.get(payloadBytes);
        int qos = buffer.get();
        boolean retain = buffer.get() != 0;
        long expireAtMs = buffer.getLong();
        int subscriptionId = buffer.getInt();
        MqttProperties properties = MqttProperties.NO_PROPERTIES;
        if (version == RECORD_V2) {
            int propertiesLen = buffer.getInt();
            if (propertiesLen < 0 || propertiesLen > buffer.remaining()) {
                return null;
            }
            if (propertiesLen > 0) {
                byte[] encodedProperties = new byte[propertiesLen];
                buffer.get(encodedProperties);
                MqttProperties decoded = MqttPropertiesCodec.decode(encodedProperties);
                properties = decoded == null ? MqttProperties.NO_PROPERTIES : decoded;
            }
        }
        String topic = new String(topicBytes, StandardCharsets.UTF_8);
        return new QueuedPublish(topic, payloadBytes, qos, retain, expireAtMs, properties, subscriptionId, 0L);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
