package com.jmqx.router;

/**
 * MQTT 5.0 订阅选项（同时兼容 MQTT 3.1.1）。
 *
 * @param qos               最大 QoS（0/1/2）
 * @param noLocal           是否禁止将本客户端发布的消息回投给自己（MQTT 5.0）
 * @param retainAsPublished 转发时是否保留原消息的 retain 标记（MQTT 5.0）
 * @param retainHandling    订阅时保留消息下发策略：0=总是下发，1=仅新订阅下发，2=不下发
 * @param subscriptionId    MQTT 5.0 Subscription Identifier（0 表示未设置）
 */
public record SubscriptionOptions(
        int qos,
        boolean noLocal,
        boolean retainAsPublished,
        int retainHandling,
        int subscriptionId
) {
    public SubscriptionOptions {
        qos = Math.max(0, Math.min(2, qos));
        retainHandling = Math.max(0, Math.min(2, retainHandling));
        subscriptionId = Math.max(0, subscriptionId);
    }

    public static SubscriptionOptions qosOnly(int qos) {
        return new SubscriptionOptions(qos, false, false, 0, 0);
    }
}
