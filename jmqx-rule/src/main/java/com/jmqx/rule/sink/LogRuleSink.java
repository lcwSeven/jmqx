package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;

import java.util.List;
import java.util.logging.Logger;

/**
 * Debug/audit logging sink.
 */
public final class LogRuleSink extends AbstractBatchedRuleSink {
    private static final Logger LOG = Logger.getLogger(LogRuleSink.class.getName());

    public LogRuleSink(String id) {
        super(id, "log", DEFAULT_QUEUE_CAPACITY, DEFAULT_MAX_BATCH_SIZE, DEFAULT_MAX_LINGER_MS, 0);
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) {
        for (RuleActionEvent event : batch) {
            LOG.info(() -> "[RULE][LOG] ruleId=" + event.ruleId()
                + ", topic=" + event.sourceTopic()
                + ", clientId=" + event.clientId()
                + ", data=" + event.data());
        }
    }
}
