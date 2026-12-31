package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import com.jmqx.rule.SinkMetrics;

/**
 * 规则动作输出 Sink 接口。
 * 实现必须保证 {@link #accept(RuleActionEvent)} 非阻塞且快速返回，慢下游绝不得反压 Broker 主链路。
 */
public interface RuleSink extends AutoCloseable {
    String id();

    String type();

    boolean accept(RuleActionEvent event);

    SinkMetrics.Snapshot metrics();

    @Override
    default void close() {
        // default no-op
    }
}
