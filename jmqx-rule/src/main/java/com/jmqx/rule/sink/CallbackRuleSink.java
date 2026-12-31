package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;

import java.util.List;

/**
 * Callback-based batched sink for custom downstream extensions and integration tests.
 */
public final class CallbackRuleSink extends AbstractBatchedRuleSink {
    private final BatchConsumer consumer;

    public CallbackRuleSink(
        String id,
        BatchConsumer consumer,
        int queueCapacity,
        int maxBatchSize,
        long maxLingerMs,
        int maxRetries
    ) {
        super(id, "callback", queueCapacity, maxBatchSize, maxLingerMs, maxRetries);
        this.consumer = consumer;
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        if (consumer != null) {
            consumer.accept(batch);
        }
    }

    @FunctionalInterface
    public interface BatchConsumer {
        void accept(List<RuleActionEvent> batch) throws Exception;
    }
}
