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
