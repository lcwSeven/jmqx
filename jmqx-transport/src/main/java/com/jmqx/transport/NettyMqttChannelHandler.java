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

package com.jmqx.transport;

import com.jmqx.protocol.BrokerMessageHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.mqtt.MqttMessage;
import io.netty.handler.codec.mqtt.MqttPublishMessage;
import io.netty.handler.timeout.IdleState;
import io.netty.handler.timeout.IdleStateEvent;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author liucaiwen
 * @date 2026/4/2
 */
public class NettyMqttChannelHandler extends SimpleChannelInboundHandler<MqttMessage> {
    private static final Logger LOG = Logger.getLogger(NettyMqttChannelHandler.class.getName());

    private final BrokerMessageHandler brokerMessageHandler;
    private final ConnectionMetrics connectionMetrics;

    public NettyMqttChannelHandler(BrokerMessageHandler brokerMessageHandler, ConnectionMetrics connectionMetrics) {
        this.brokerMessageHandler = brokerMessageHandler;
        this.connectionMetrics = connectionMetrics;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        connectionMetrics.onConnected();
        LOG.fine(() -> "[CONNECT] accepted remote=" + ctx.channel().remoteAddress());
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, MqttMessage message) {
        if (message instanceof MqttPublishMessage publishMessage) {
            connectionMetrics.addInboundBytes(publishMessage.payload().readableBytes());
        }
        LOG.fine(() -> "[RECV] remote=" + ctx.channel().remoteAddress() + ", type=" + message.fixedHeader().messageType());
        brokerMessageHandler.onMessage(ctx, message);
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent idleEvent && idleEvent.state() == IdleState.READER_IDLE) {
            LOG.fine(() -> "[KEEPALIVE] reader idle timeout, closing remote=" + ctx.channel().remoteAddress());
            ctx.close();
            return;
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        connectionMetrics.onDisconnected();
        LOG.fine(() -> "[DISCONNECT] remote=" + ctx.channel().remoteAddress());
        brokerMessageHandler.onDisconnect(ctx.channel());
    }

    @Override
    public void channelWritabilityChanged(ChannelHandlerContext ctx) throws Exception {
        brokerMessageHandler.onWritabilityChanged(ctx.channel());
        super.channelWritabilityChanged(ctx);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        LOG.log(Level.WARNING, "[ERROR] remote=" + ctx.channel().remoteAddress() + ", message=" + cause.getMessage(), cause);
        // Only close here. The broker's disconnect cleanup runs from channelInactive, exactly once;
        // calling it here as well used to publish the will message twice.
        ctx.close();
    }
}
