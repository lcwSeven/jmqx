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
