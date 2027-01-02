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
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Consensus log command codec supporting both single and batch (BatchMetadataCommand) encoding,
 * with backward compatibility for the legacy headerless single-command format.
 */
public final class MetadataCommandCodec {
    private static final Logger LOG = Logger.getLogger(MetadataCommandCodec.class.getName());
    private static final short MAGIC = (short) 0x4A43;
    private static final byte TAG_SINGLE = 1;
    private static final byte TAG_BATCH = 2;

    private MetadataCommandCodec() {
    }

    public static byte[] encodeSingle(MetadataCommand command) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(192);
            DataOutputStream data = new DataOutputStream(out);
            data.writeShort(MAGIC);
            data.writeByte(TAG_SINGLE);
            writeCommand(data, command);
            data.flush();
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("encode single metadata command failed", exception);
        }
    }

    public static byte[] encodeBatch(List<MetadataCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            throw new IllegalArgumentException("commands must not be empty");
        }
        if (commands.size() == 1) {
            return encodeSingle(commands.get(0));
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(256, commands.size() * 128));
            DataOutputStream data = new DataOutputStream(out);
            data.writeShort(MAGIC);
            data.writeByte(TAG_BATCH);
            data.writeInt(commands.size());
            for (MetadataCommand command : commands) {
                writeCommand(data, command);
            }
            data.flush();
            return out.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("encode batch metadata commands failed", exception);
        }
    }

    public static List<MetadataCommand> decodeBatch(ByteBuffer buffer) {
        if (buffer == null || !buffer.hasRemaining()) {
            return List.of();
        }
        try {
            ByteBuffer copy = buffer.slice();
            byte[] bytes = new byte[copy.remaining()];
            copy.get(bytes);
            if (bytes.length >= 3 && ((bytes[0] << 8) | (bytes[1] & 0xFF)) == MAGIC) {
                DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes, 2, bytes.length - 2));
                byte tag = input.readByte();
                if (tag == TAG_SINGLE) {
                    MetadataCommand command = readCommand(input);
                    return command == null ? List.of() : List.of(command);
                }
                if (tag == TAG_BATCH) {
                    int count = input.readInt();
                    if (count <= 0) {
                        return List.of();
                    }
                    List<MetadataCommand> result = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        MetadataCommand command = readCommand(input);
                        if (command != null) {
                            result.add(command);
                        }
                    }
                    return result;
                }
                LOG.warning("[CLUSTER][CODEC] unknown command tag=" + tag);
                return List.of();
            }
            // Backward compatibility with legacy single-command format without magic/tag
            DataInputStream legacy = new DataInputStream(new ByteArrayInputStream(bytes));
            MetadataCommand command = readCommand(legacy);
            return command == null ? List.of() : List.of(command);
        } catch (Exception exception) {
            LOG.warning("[CLUSTER][CODEC] decode metadata command failed: " + exception.getMessage());
            return List.of();
        }
    }

    private static void writeCommand(DataOutputStream out, MetadataCommand command) throws Exception {
        if (command == null) {
            out.writeBoolean(false);
            return;
        }
        out.writeBoolean(true);
        writeNullable(out, command.namespace());
        writeNullable(out, command.operation());
        writeNullable(out, command.key());
        writeNullable(out, command.value());
        writeNullable(out, command.sourceNodeId());
    }

    private static MetadataCommand readCommand(DataInputStream input) throws Exception {
        if (!input.readBoolean()) {
            return null;
        }
        return new MetadataCommand(
                readNullable(input),
                readNullable(input),
                readNullable(input),
                readNullable(input),
                readNullable(input)
        );
    }

    private static void writeNullable(DataOutputStream out, String value) throws Exception {
        if (value == null) {
            out.writeBoolean(false);
            return;
        }
        out.writeBoolean(true);
        out.writeUTF(value);
    }

    private static String readNullable(DataInputStream input) throws Exception {
        if (!input.readBoolean()) {
            return null;
        }
        return input.readUTF();
    }
}
