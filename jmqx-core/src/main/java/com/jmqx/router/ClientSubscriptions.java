package com.jmqx.router;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 客户端订阅快照容器。
 * 使用 topicFilter -> SubscriptionOptions 的并发映射，同时兼容旧的 QoS 视图。
 *
 * @author liucaiwen
 * @date 2026/4/11
 */
public class ClientSubscriptions {
    /**
     * 当前客户端的订阅集合，key 为 topicFilter，value 为 SubscriptionOptions。
     */
    private final ConcurrentMap<String, SubscriptionOptions> subscriptions = new ConcurrentHashMap<>();

    /**
     * 新增或更新订阅（兼容旧接口）。
     *
     * @return true 表示新增订阅；false 表示更新已有订阅
     */
    public boolean put(String topicFilter, int qos) {
        return put(topicFilter, SubscriptionOptions.qosOnly(qos));
    }

    /**
     * 新增或更新带 MQTT 5.0 选项的订阅。
     *
     * @return true 表示新增订阅；false 表示更新已有订阅
     */
    public boolean put(String topicFilter, SubscriptionOptions options) {
        SubscriptionOptions effective = options == null ? SubscriptionOptions.qosOnly(0) : options;
        SubscriptionOptions previous = subscriptions.put(topicFilter, effective);
        return previous == null;
    }

    /**
     * 获取指定 topicFilter 的订阅选项。
     */
    public SubscriptionOptions getOptions(String topicFilter) {
        return subscriptions.get(topicFilter);
    }

    /**
     * 删除订阅。
     */
    public boolean removeIfPresent(String topicFilter) {
        return subscriptions.remove(topicFilter) != null;
    }

    /**
     * 当前客户端是否没有任何订阅。
     */
    public boolean isEmpty() {
        return subscriptions.isEmpty();
    }

    /**
     * 生成只读订阅快照（topicFilter -> qos）。
     */
    public Map<String, Integer> snapshot() {
        if (subscriptions.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, Integer> copy = new HashMap<>(subscriptions.size());
        subscriptions.forEach((topicFilter, options) -> copy.put(topicFilter, options.qos()));
        return Collections.unmodifiableMap(copy);
    }

    /**
     * 生成只读订阅选项快照（topicFilter -> SubscriptionOptions）。
     */
    public Map<String, SubscriptionOptions> optionsSnapshot() {
        if (subscriptions.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new HashMap<>(subscriptions));
    }
}
