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
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.DecoderException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetadataWireCodecTest {
    @Test
    void shouldRoundTripSubmitRequest() {
        MetadataWireMessage message = new MetadataWireMessage(
            MetadataMessageType.SUBMIT_REQUEST,
            1001L,
            new MetadataCommand("route.subscription", "upsert", "topic-a", "client-a", "core-1"),
            0L,
            0L,
            null,
            false,
            null,
            null
        );

        EmbeddedChannel encoderChannel = new EmbeddedChannel(MetadataWireCodec.encoder());
        EmbeddedChannel decoderChannel = new EmbeddedChannel(MetadataWireCodec.decoder());

        encoderChannel.writeOutbound(message);
        ByteBuf encoded = encoderChannel.readOutbound();
        assertNotNull(encoded);

        decoderChannel.writeInbound(encoded.retainedDuplicate());
        MetadataWireMessage decoded = decoderChannel.readInbound();

        assertNotNull(decoded);
        assertEquals(message.type(), decoded.type());
        assertEquals(message.requestId(), decoded.requestId());
        assertEquals(message.command(), decoded.command());
    }

    @Test
    void shouldRejectPayloadWhenCrcDoesNotMatch() {
        MetadataWireMessage message = new MetadataWireMessage(
            MetadataMessageType.ACK_RESPONSE,
            2002L,
            null,
            0L,
            0L,
            null,
            true,
            null,
            null
        );

        EmbeddedChannel encoderChannel = new EmbeddedChannel(MetadataWireCodec.encoder());
        EmbeddedChannel decoderChannel = new EmbeddedChannel(MetadataWireCodec.decoder());

        encoderChannel.writeOutbound(message);
        ByteBuf encoded = encoderChannel.readOutbound();
        assertNotNull(encoded);

        int lastIndex = encoded.writerIndex() - 1;
        encoded.setByte(lastIndex, encoded.getByte(lastIndex) ^ 0x01);

        DecoderException exception = assertThrows(
            DecoderException.class,
            () -> decoderChannel.writeInbound(encoded.retainedDuplicate())
        );

        assertTrue(exception.getCause() instanceof IllegalStateException);
        assertEquals("metadata payload crc mismatch", exception.getCause().getMessage());
    }

    @Test
    void shouldRoundTripSubmitBatchRequest() {
        List<MetadataCommand> commands = List.of(
            new MetadataCommand("route.subscription", "register", "a/1", null, "n1"),
            new MetadataCommand("session.client", "online", "c1", "100", "n2")
        );
        MetadataWireMessage message = MetadataWireMessage.submitBatchRequest(3003L, commands);

        EmbeddedChannel encoderChannel = new EmbeddedChannel(MetadataWireCodec.encoder());
        EmbeddedChannel decoderChannel = new EmbeddedChannel(MetadataWireCodec.decoder());

        encoderChannel.writeOutbound(message);
        ByteBuf encoded = encoderChannel.readOutbound();
        assertNotNull(encoded);

        decoderChannel.writeInbound(encoded.retainedDuplicate());
        MetadataWireMessage decoded = decoderChannel.readInbound();

        assertNotNull(decoded);
        assertEquals(MetadataMessageType.SUBMIT_BATCH_REQUEST, decoded.type());
        assertEquals(3003L, decoded.requestId());
        assertEquals(commands, decoded.commands());
    }
}
