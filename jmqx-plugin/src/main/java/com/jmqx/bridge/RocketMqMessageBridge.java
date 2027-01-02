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

package com.jmqx.bridge;

import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;

import java.util.logging.Logger;

/**
 * @author liucaiwen
 * @date 2026/4/7
 */
public class RocketMqMessageBridge implements MessageBridge {
    private static final Logger LOG = Logger.getLogger(RocketMqMessageBridge.class.getName());

    private final String topic;
    private final boolean syncSend;
    private final int timeoutMs;
    private final DefaultMQProducer producer;

    public RocketMqMessageBridge(BridgeProperties properties) {
        this.topic = properties.getRocketmqTopic();
        this.syncSend = properties.isRocketmqSyncSend();
        this.timeoutMs = Math.max(properties.getRocketmqTimeoutMs(), 100);
        this.producer = new DefaultMQProducer(properties.getRocketmqProducerGroup());
        this.producer.setNamesrvAddr(properties.getRocketmqNameServer());
        try {
            this.producer.start();
        } catch (Exception e) {
            throw new IllegalStateException("start rocketmq producer failed", e);
        }
    }

    @Override
    public void publish(BridgeMessage message) {
        try {
            Message mqMessage = new Message(topic, toTag(message.topic()), message.payload());
            fillMessageProperties(mqMessage, message);
            if (syncSend) {
                producer.send(mqMessage, timeoutMs);
                return;
            }
            producer.sendOneway(mqMessage);
        } catch (Exception e) {
            LOG.warning("[BRIDGE][ROCKETMQ] send failed topic=" + message.topic() + ", error=" + e.getMessage());
        }
    }

    @Override
    public void close() {
        try {
            producer.shutdown();
        } catch (Exception ignored) {
        }
    }

    private static void fillMessageProperties(Message mqMessage, BridgeMessage message) {
        String topic = nullToEmpty(message.topic());
        String clientId = nullToEmpty(message.clientId());
        mqMessage.putUserProperty("mqttTopic", topic);
        mqMessage.putUserProperty("clientId", clientId);
        mqMessage.putUserProperty("qos", Integer.toString(message.qos()));
        mqMessage.putUserProperty("retain", Boolean.toString(message.retain()));
        mqMessage.putUserProperty("publishedAt", Long.toString(message.publishedAt()));
        mqMessage.setKeys(clientId + ":" + topic);
    }

    private static String toTag(String mqttTopic) {
        if (mqttTopic == null || mqttTopic.isBlank()) {
            return "mqtt";
        }
        String normalized = mqttTopic.replace('/', '_').replace('+', 'p').replace('#', 's');
        if (normalized.length() > 120) {
            return normalized.substring(0, 120);
        }
        return normalized;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
