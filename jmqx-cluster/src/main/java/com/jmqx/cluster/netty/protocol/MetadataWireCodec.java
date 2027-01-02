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

package com.jmqx.cluster.netty.protocol;

import com.jmqx.cluster.MetadataCommand;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.MessageToByteEncoder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Custom binary protocol codec for metadata (reads and writes Netty ByteBuf directly without ByteArrayOutputStream copies).
 * Wire layout: magic(2) / version(1) / type(1) / requestId(8) / payloadLength(4) / payload(N) / crc32(4).
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public final class MetadataWireCodec {
    private static final short MAGIC = (short) 0x4A51;
    private static final byte VERSION = 1;
    private static final int HEADER_SIZE = 2 + 1 + 1 + 8 + 4;
    private static final int FOOTER_SIZE = 4;

    private MetadataWireCodec() {
    }

    public static MessageToByteEncoder<MetadataWireMessage> encoder() {
        return new Encoder();
    }

    public static ByteToMessageDecoder decoder() {
        return new Decoder();
    }

    private static final class Encoder extends MessageToByteEncoder<MetadataWireMessage> {
        @Override
        protected void encode(ChannelHandlerContext ctx, MetadataWireMessage msg, ByteBuf out) {
            out.writeShort(MAGIC);
            out.writeByte(VERSION);
            out.writeByte(msg.type());
            out.writeLong(msg.requestId());
            int lengthIndex = out.writerIndex();
            out.writeInt(0);
            int payloadStart = out.writerIndex();
            writePayload(out, msg);
            int payloadLength = out.writerIndex() - payloadStart;
            out.setInt(lengthIndex, payloadLength);
            out.writeInt(crc32(out, payloadStart, payloadLength));
        }
    }

    private static final class Decoder extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
            if (in.readableBytes() < HEADER_SIZE + FOOTER_SIZE) {
                return;
            }
            int readerStart = in.readerIndex();
            short magic = in.getShort(readerStart);
            if (magic != MAGIC) {
                throw new IllegalStateException("invalid metadata frame magic");
            }
            byte version = in.getByte(readerStart + 2);
            if (version != VERSION) {
                throw new IllegalStateException("unsupported metadata frame version: " + version);
            }
            byte type = in.getByte(readerStart + 3);
            long requestId = in.getLong(readerStart + 4);
            int payloadLength = in.getInt(readerStart + 12);
            if (payloadLength < 0) {
                throw new IllegalStateException("invalid metadata payload length: " + payloadLength);
            }
            if (in.readableBytes() < HEADER_SIZE + payloadLength + FOOTER_SIZE) {
                return;
            }
            int payloadStart = readerStart + HEADER_SIZE;
            int expectedCrc = in.getInt(payloadStart + payloadLength);
            if (expectedCrc != crc32(in, payloadStart, payloadLength)) {
                throw new IllegalStateException("metadata payload crc mismatch");
            }
            in.readerIndex(payloadStart);
            MetadataWireMessage decoded = readPayload(in, type, requestId);
            in.readerIndex(payloadStart + payloadLength + FOOTER_SIZE);
            out.add(decoded);
        }
    }

    private static void writePayload(ByteBuf out, MetadataWireMessage message) {
        switch (message.type()) {
            case MetadataMessageType.SUBMIT_REQUEST -> writeCommand(out, message.command());
            case MetadataMessageType.SUBMIT_BATCH_REQUEST -> {
                List<MetadataCommand> commands = message.commands();
                int count = commands == null ? 0 : commands.size();
                out.writeInt(count);
                for (int i = 0; i < count; i++) {
                    writeCommand(out, commands.get(i));
                }
            }
            case MetadataMessageType.SUBMIT_RESPONSE -> {
                out.writeLong(message.logIndex());
                out.writeBoolean(message.success());
                writeNullable(out, message.leaderEndpoint());
                writeNullable(out, message.errorMessage());
            }
            case MetadataMessageType.SUBSCRIBE_REQUEST,
                 MetadataMessageType.ACK_REQUEST -> {
                writeNullable(out, message.nodeId());
                out.writeLong(message.lastAppliedLogIndex());
            }
            case MetadataMessageType.EVENT -> {
                writeCommand(out, message.command());
                out.writeLong(message.logIndex());
            }
            case MetadataMessageType.ACK_RESPONSE -> out.writeBoolean(message.success());
            case MetadataMessageType.RESET -> out.writeLong(message.logIndex());
            default -> throw new IllegalStateException("unsupported metadata message type: " + message.type());
        }
    }

    private static MetadataWireMessage readPayload(ByteBuf in, byte type, long requestId) {
        return switch (type) {
            case MetadataMessageType.SUBMIT_REQUEST -> new MetadataWireMessage(
                type, requestId, readCommand(in), 0L, 0L, null, false, null, null
            );
            case MetadataMessageType.SUBMIT_BATCH_REQUEST -> {
                int count = in.readInt();
                List<MetadataCommand> commands = count <= 0 ? List.of() : new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    MetadataCommand command = readCommand(in);
                    if (command != null) {
                        commands.add(command);
                    }
                }
                yield new MetadataWireMessage(type, requestId, null, 0L, 0L, null, false, null, null, commands);
            }
            case MetadataMessageType.SUBMIT_RESPONSE -> new MetadataWireMessage(
                type,
                requestId,
                null,
                in.readLong(),
                0L,
                null,
                in.readBoolean(),
                readNullable(in),
                readNullable(in)
            );
            case MetadataMessageType.SUBSCRIBE_REQUEST,
                 MetadataMessageType.ACK_REQUEST -> {
                String nodeId = readNullable(in);
                long lastAppliedLogIndex = in.readLong();
                yield new MetadataWireMessage(
                    type, requestId, null, 0L, lastAppliedLogIndex, nodeId, false, null, null
                );
            }
            case MetadataMessageType.EVENT -> new MetadataWireMessage(
                type, requestId, readCommand(in), in.readLong(), 0L, null, false, null, null
            );
            case MetadataMessageType.ACK_RESPONSE -> new MetadataWireMessage(
                type, requestId, null, 0L, 0L, null, in.readBoolean(), null, null
            );
            case MetadataMessageType.RESET -> new MetadataWireMessage(
                type, requestId, null, in.readLong(), 0L, null, false, null, null
            );
            default -> throw new IllegalStateException("unsupported metadata message type: " + type);
        };
    }

    private static void writeCommand(ByteBuf out, MetadataCommand command) {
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

    private static MetadataCommand readCommand(ByteBuf in) {
        if (!in.readBoolean()) {
            return null;
        }
        return new MetadataCommand(
            readNullable(in),
            readNullable(in),
            readNullable(in),
            readNullable(in),
            readNullable(in)
        );
    }

    private static void writeNullable(ByteBuf out, String value) {
        if (value == null) {
            out.writeBoolean(false);
            return;
        }
        out.writeBoolean(true);
        int lengthIndex = out.writerIndex();
        out.writeShort(0);
        int written = ByteBufUtil.writeUtf8(out, value);
        if (written > 0xFFFF) {
            throw new IllegalStateException("utf8 string exceeds 65535 bytes: " + written);
        }
        out.setShort(lengthIndex, written);
    }

    private static String readNullable(ByteBuf in) {
        if (!in.readBoolean()) {
            return null;
        }
        int length = in.readUnsignedShort();
        String value = in.toString(in.readerIndex(), length, StandardCharsets.UTF_8);
        in.skipBytes(length);
        return value;
    }

    private static int crc32(ByteBuf buf, int offset, int length) {
        CRC32 crc32 = new CRC32();
        if (buf.hasArray()) {
            crc32.update(buf.array(), buf.arrayOffset() + offset, length);
        } else {
            crc32.update(buf.nioBuffer(offset, length));
        }
        return (int) crc32.getValue();
    }
}
