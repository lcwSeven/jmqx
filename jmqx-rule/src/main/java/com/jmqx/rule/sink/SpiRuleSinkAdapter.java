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

package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import com.jmqx.spi.SpiRuleActionEvent;
import com.jmqx.spi.SpiRuleSink;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Adapts an external {@link SpiRuleSink} plugin to the broker's bounded asynchronous micro-batch sink.
 */
public final class SpiRuleSinkAdapter extends AbstractBatchedRuleSink {
    private static final Logger LOG = Logger.getLogger(SpiRuleSinkAdapter.class.getName());

    private final SpiRuleSink delegate;

    public SpiRuleSinkAdapter(SpiRuleSink delegate) {
        this(delegate, DEFAULT_QUEUE_CAPACITY, DEFAULT_MAX_BATCH_SIZE, DEFAULT_MAX_LINGER_MS, DEFAULT_MAX_RETRIES);
    }

    public SpiRuleSinkAdapter(
        SpiRuleSink delegate,
        int queueCapacity,
        int maxBatchSize,
        long maxLingerMs,
        int maxRetries
    ) {
        super(
            Objects.requireNonNull(delegate, "delegate").id(),
            delegate.type(),
            queueCapacity,
            maxBatchSize,
            maxLingerMs,
            maxRetries
        );
        this.delegate = delegate;
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        List<SpiRuleActionEvent> events = new ArrayList<>(batch.size());
        for (RuleActionEvent event : batch) {
            events.add(new SpiRuleActionEvent(
                event.ruleId(),
                event.sourceTopic(),
                event.clientId(),
                event.data(),
                event.matchedAtMs()
            ));
        }
        delegate.writeBatch(events);
    }

    @Override
    public void close() {
        super.close();
        try {
            delegate.close();
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "[RULE][SPI] failed to close sink id=" + id(), ex);
        }
    }
}
