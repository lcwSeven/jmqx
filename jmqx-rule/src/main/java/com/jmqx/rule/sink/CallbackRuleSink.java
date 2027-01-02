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
