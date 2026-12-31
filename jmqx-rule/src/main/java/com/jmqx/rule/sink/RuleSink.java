package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import com.jmqx.rule.SinkMetrics;

/**
 * Rule action output sink interface.
 * Implementations must guarantee that {@link #accept(RuleActionEvent)} is non-blocking and returns quickly; slow downstreams must never apply backpressure to the broker hot path.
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
