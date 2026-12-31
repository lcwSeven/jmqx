package com.jmqx.store.retained;

/**
 * 保留消息实体。
 *
 * @param topic      消息主题
 * @param payload    消息体
 * @param qos        QoS 等级
 * @param retain     是否保留标记
 * @param expireAtMs 过期时间戳（毫秒，0 表示永不过期）
 * @author liucaiwen
 * @date 2026/4/2
 */
public record RetainedMessage(String topic,
                              byte[] payload,
                              int qos,
                              boolean retain,
                              long expireAtMs) {
    public RetainedMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L);
    }

    public boolean isExpired(long nowMs) {
        return expireAtMs > 0L && nowMs >= expireAtMs;
    }
}
