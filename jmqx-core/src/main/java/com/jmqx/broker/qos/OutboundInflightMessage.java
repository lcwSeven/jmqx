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

package com.jmqx.broker.qos;

import io.netty.handler.codec.mqtt.MqttQoS;

/**
 * Unified outbound inflight message model.
 * Holds state for both QoS 1 and QoS 2 to reduce branching duplication.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record OutboundInflightMessage(
    int qos,
    String topic,
    byte[] payload,
    Qos2State qos2State,
    long lastSentAtMs,
    int retryCount
) {
    public static OutboundInflightMessage qos1(String topic, byte[] payload, long sentAtMs, int retryCount) {
        return new OutboundInflightMessage(MqttQoS.AT_LEAST_ONCE.value(), topic, payload, null, sentAtMs, retryCount);
    }

    public static OutboundInflightMessage qos2WaitPubRec(String topic, byte[] payload, long sentAtMs) {
        return new OutboundInflightMessage(MqttQoS.EXACTLY_ONCE.value(), topic, payload, Qos2State.WAIT_PUBREC, sentAtMs, 0);
    }

    public static OutboundInflightMessage qos2(String topic, byte[] payload, Qos2State state, long sentAtMs) {
        return new OutboundInflightMessage(MqttQoS.EXACTLY_ONCE.value(), topic, payload, state, sentAtMs, 0);
    }

    public OutboundInflightMessage toQos2WaitPubComp(long sentAtMs) {
        return new OutboundInflightMessage(qos, topic, payload, Qos2State.WAIT_PUBCOMP, sentAtMs, retryCount);
    }

    public OutboundInflightMessage nextQos1Retry(long sentAtMs) {
        return new OutboundInflightMessage(qos, topic, payload, qos2State, sentAtMs, retryCount + 1);
    }

    public OutboundInflightMessage nextQos2Retry(long sentAtMs) {
        return new OutboundInflightMessage(qos, topic, payload, qos2State, sentAtMs, retryCount + 1);
    }
}
