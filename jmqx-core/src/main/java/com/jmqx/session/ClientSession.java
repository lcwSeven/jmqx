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

package com.jmqx.session;

import io.netty.channel.Channel;
import io.netty.handler.codec.mqtt.MqttVersion;

import java.time.Instant;

/**
 * @author liucaiwen
 * @date 2026/4/2
 */
public record ClientSession(
    String clientId,
    Channel channel,
    String connectionType,
    boolean cleanStart,
    long sessionExpiryIntervalSeconds,
    String username,
    String serviceNodeIp,
    int keepAliveSeconds,
    boolean superuser,
    Instant connectedAt,
    MqttVersion protocolVersion
) {
    public ClientSession {
        if (protocolVersion == null) {
            protocolVersion = MqttVersion.MQTT_3_1_1;
        }
    }

    public ClientSession(
        String clientId,
        Channel channel,
        String connectionType,
        boolean cleanStart,
        long sessionExpiryIntervalSeconds,
        String username,
        String serviceNodeIp,
        int keepAliveSeconds,
        boolean superuser,
        Instant connectedAt
    ) {
        this(
            clientId,
            channel,
            connectionType,
            cleanStart,
            sessionExpiryIntervalSeconds,
            username,
            serviceNodeIp,
            keepAliveSeconds,
            superuser,
            connectedAt,
            MqttVersion.MQTT_3_1_1
        );
    }
}
