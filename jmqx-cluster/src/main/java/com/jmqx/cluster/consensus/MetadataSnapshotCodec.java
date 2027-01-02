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

package com.jmqx.cluster.consensus;

import com.jmqx.cluster.MetadataCommand;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Atomic, CRC32-verified binary codec for SOFAJRaft metadata snapshots.
 * Uses length-prefixed UTF-8 byte arrays (no 64 KB {@code writeUTF} limit) so large retained
 * payloads or configuration blobs serialize safely.
 */
public final class MetadataSnapshotCodec {
    public static final String SNAPSHOT_FILE_NAME = "jmqx-metadata-snapshot.bin";
    private static final int MAGIC = 0x4A4D534E; // "JMSN"
    private static final short FORMAT_VERSION = 1;
    // magic(4) + version(2) + appliedCommandCount(8) + commandCount(4) + crc32(4)
    private static final int MIN_SNAPSHOT_BYTES = 22;

    private MetadataSnapshotCodec() {
    }

    public static void writeAtomic(Path directory, CompactedMetadataState.SnapshotData data) throws IOException {
        Files.createDirectories(directory);
        byte[] encoded = encode(data);
        Path target = directory.resolve(SNAPSHOT_FILE_NAME);
        Path tmp = directory.resolve(SNAPSHOT_FILE_NAME + ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(
                tmp,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            )) {
                ByteBuffer buf = ByteBuffer.wrap(encoded);
                while (buf.hasRemaining()) {
                    channel.write(buf);
                }
                channel.force(true);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException exception) {
            try {
                Files.deleteIfExists(tmp);
            } catch (IOException ignored) {
                // Best-effort cleanup of incomplete temporary file.
            }
            throw exception;
        }
    }

    public static CompactedMetadataState.SnapshotData readVerified(Path snapshotFile) throws IOException {
        byte[] raw = Files.readAllBytes(snapshotFile);
        return decodeVerified(raw);
    }

    static byte[] encode(CompactedMetadataState.SnapshotData data) throws IOException {
        List<MetadataCommand> commands = data == null ? List.of() : data.commands();
        long appliedCount = data == null ? 0L : Math.max(0L, data.appliedCommandCount());
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(128, commands.size() * 128));
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(MAGIC);
        dos.writeShort(FORMAT_VERSION);
        dos.writeLong(appliedCount);
        dos.writeInt(commands.size());
        for (MetadataCommand command : commands) {
            writeNullableString(dos, command == null ? null : command.namespace());
            writeNullableString(dos, command == null ? null : command.operation());
            writeNullableString(dos, command == null ? null : command.key());
            writeNullableString(dos, command == null ? null : command.value());
            writeNullableString(dos, command == null ? null : command.sourceNodeId());
        }
        dos.flush();
        byte[] payload = out.toByteArray();
        CRC32 crc32 = new CRC32();
        crc32.update(payload);
        ByteArrayOutputStream framed = new ByteArrayOutputStream(payload.length + 4);
        framed.write(payload);
        int checksum = (int) crc32.getValue();
        framed.write((checksum >>> 24) & 0xFF);
        framed.write((checksum >>> 16) & 0xFF);
        framed.write((checksum >>> 8) & 0xFF);
        framed.write(checksum & 0xFF);
        return framed.toByteArray();
    }

    static CompactedMetadataState.SnapshotData decodeVerified(byte[] raw) throws IOException {
        if (raw == null || raw.length < MIN_SNAPSHOT_BYTES) {
            throw new IOException("snapshot file too small: " + (raw == null ? 0 : raw.length) + " bytes");
        }
        int bodyLen = raw.length - 4;
        int expectedCrc = ((raw[bodyLen] & 0xFF) << 24)
            | ((raw[bodyLen + 1] & 0xFF) << 16)
            | ((raw[bodyLen + 2] & 0xFF) << 8)
            | (raw[bodyLen + 3] & 0xFF);
        CRC32 crc32 = new CRC32();
        crc32.update(raw, 0, bodyLen);
        int actualCrc = (int) crc32.getValue();
        if (expectedCrc != actualCrc) {
            throw new IOException("snapshot CRC32 mismatch: expected=" + Integer.toHexString(expectedCrc)
                + ", actual=" + Integer.toHexString(actualCrc));
        }

        DataInputStream dis = new DataInputStream(new ByteArrayInputStream(raw, 0, bodyLen));
        int magic = dis.readInt();
        if (magic != MAGIC) {
            throw new IOException("invalid snapshot magic: 0x" + Integer.toHexString(magic));
        }
        short version = dis.readShort();
        if (version != FORMAT_VERSION) {
            throw new IOException("unsupported snapshot format version: " + version);
        }
        long appliedCount = dis.readLong();
        if (appliedCount < 0L) {
            throw new IOException("invalid appliedCommandCount: " + appliedCount);
        }
        int commandCount = dis.readInt();
        if (commandCount < 0 || commandCount > dis.available()) {
            throw new IOException("invalid snapshot commandCount: " + commandCount);
        }
        List<MetadataCommand> commands = new ArrayList<>(commandCount);
        for (int i = 0; i < commandCount; i++) {
            String namespace = readNullableString(dis);
            String operation = readNullableString(dis);
            String key = readNullableString(dis);
            String value = readNullableString(dis);
            String sourceNodeId = readNullableString(dis);
            commands.add(new MetadataCommand(namespace, operation, key, value, sourceNodeId));
        }
        if (dis.available() != 0) {
            throw new IOException("unexpected trailing bytes in snapshot: " + dis.available());
        }
        return new CompactedMetadataState.SnapshotData(appliedCount, commands);
    }

    private static void writeNullableString(DataOutputStream dos, String value) throws IOException {
        if (value == null) {
            dos.writeInt(-1);
            return;
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        dos.writeInt(bytes.length);
        if (bytes.length > 0) {
            dos.write(bytes);
        }
    }

    private static String readNullableString(DataInputStream dis) throws IOException {
        int len = dis.readInt();
        if (len == -1) {
            return null;
        }
        if (len < 0 || len > dis.available()) {
            throw new IOException("invalid string length in snapshot: " + len);
        }
        if (len == 0) {
            return "";
        }
        byte[] bytes = dis.readNBytes(len);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
