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
