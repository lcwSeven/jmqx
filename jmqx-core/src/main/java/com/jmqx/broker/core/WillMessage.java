package com.jmqx.broker.core;

/**
 * 连接建立时缓存的遗嘱消息（支持 MQTT 5.0 延迟发布与消息过期时间）。
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record WillMessage(
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long willDelayIntervalSeconds,
        long messageExpiryIntervalSeconds
) {
    public WillMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L, 0L);
    }
}
