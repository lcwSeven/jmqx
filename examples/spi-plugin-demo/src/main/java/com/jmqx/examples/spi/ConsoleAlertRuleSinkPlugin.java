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

package com.jmqx.examples.spi;

import com.jmqx.spi.RuleSinkPlugin;
import com.jmqx.spi.SpiRuleActionEvent;
import com.jmqx.spi.SpiRuleSink;

import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Sample {@link RuleSinkPlugin} that writes matched SQL rule events to the logger with a custom prefix.
 */
public final class ConsoleAlertRuleSinkPlugin implements RuleSinkPlugin {
    private static final Logger LOG = Logger.getLogger(ConsoleAlertRuleSinkPlugin.class.getName());

    @Override
    public String type() {
        return "console-alert";
    }

    @Override
    public SpiRuleSink create(String sinkId, Map<String, Object> config) {
        Object rawPrefix = config == null ? null : config.get("prefix");
        String prefix = (rawPrefix instanceof String s && !s.isBlank()) ? s.trim() : "[ALERT]";
        return new SpiRuleSink() {
            @Override
            public String id() {
                return sinkId;
            }

            @Override
            public String type() {
                return "console-alert";
            }

            @Override
            public void writeBatch(List<SpiRuleActionEvent> batch) {
                for (SpiRuleActionEvent event : batch) {
                    LOG.info(() -> prefix + " ruleId=" + event.ruleId()
                        + ", topic=" + event.sourceTopic()
                        + ", clientId=" + event.clientId()
                        + ", data=" + event.data());
                }
            }
        };
    }
}
