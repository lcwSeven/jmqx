package com.jmqx.session;

import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.mqtt.MqttVersion;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalSessionRegistryTest {

    @Test
    void shouldRemoveOnlyTheSessionBoundToTheGivenChannel() {
        LocalSessionRegistry registry = new LocalSessionRegistry();
        Channel oldChannel = new EmbeddedChannel();
        Channel newChannel = new EmbeddedChannel();
        try {
            registry.register(session("dup", oldChannel));
            registry.register(session("dup", newChannel));

            // The old connection's late cleanup must not touch the takeover session ...
            assertFalse(registry.remove("dup", oldChannel));
            assertSame(newChannel, registry.get("dup").orElseThrow().channel());
            assertFalse(registry.remove("other", newChannel));

            // ... while the owning connection removes it.
            assertTrue(registry.remove("dup", newChannel));
            assertTrue(registry.get("dup").isEmpty());
            assertFalse(registry.remove("dup", newChannel));
        } finally {
            oldChannel.close();
            newChannel.close();
        }
    }

    private static ClientSession session(String clientId, Channel channel) {
        return new ClientSession(clientId, channel, "mqtt", true, 0L, clientId, "127.0.0.1", 60, false,
            Instant.now(), MqttVersion.MQTT_5);
    }
}
