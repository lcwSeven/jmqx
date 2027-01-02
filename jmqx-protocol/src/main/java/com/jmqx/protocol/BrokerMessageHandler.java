package com.jmqx.protocol;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.mqtt.MqttMessage;

/**
 * @author liucaiwen
 * @date 2026/4/7
 */
public interface BrokerMessageHandler {
    /**
     * Handles a connection message.
     * @param ctx ctx
     * @param message message
     */
    void onMessage(ChannelHandlerContext ctx, MqttMessage message);

    /**
     * Handles a disconnect message.
     * @param channel channel
     */
    void onDisconnect(Channel channel);

    /**
     * Reports that {@link Channel#isWritable()} changed for a connection, i.e. the pending write buffer
     * crossed a watermark of the channel's {@code WRITE_BUFFER_WATER_MARK}.
     * @param channel channel
     */
    default void onWritabilityChanged(Channel channel) {
    }
}
