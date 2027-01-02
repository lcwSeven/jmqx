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
import com.jmqx.rule.RuleEvalContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Republish action sink: renders {@code ${topic}}, {@code ${clientid}}, and {@code ${field}} templates and republishes back to the broker.
 */
public final class RepublishRuleSink extends AbstractBatchedRuleSink {
    private final String topicTemplate;
    private final int qos;
    private final boolean retain;
    private final RepublishTarget target;

    public RepublishRuleSink(String id, String topicTemplate, int qos, boolean retain, RepublishTarget target) {
        this(id, topicTemplate, qos, retain, target, DEFAULT_QUEUE_CAPACITY, DEFAULT_MAX_BATCH_SIZE, DEFAULT_MAX_LINGER_MS);
    }

    public RepublishRuleSink(
        String id,
        String topicTemplate,
        int qos,
        boolean retain,
        RepublishTarget target,
        int queueCapacity,
        int maxBatchSize,
        long maxLingerMs
    ) {
        super(id, "republish", queueCapacity, maxBatchSize, maxLingerMs, DEFAULT_MAX_RETRIES);
        this.topicTemplate = topicTemplate == null ? "" : topicTemplate;
        this.qos = Math.max(0, Math.min(2, qos));
        this.retain = retain;
        this.target = target;
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        if (target == null) {
            return;
        }
        for (RuleActionEvent event : batch) {
            String renderedTopic = renderTemplate(topicTemplate, event);
            if (renderedTopic.isBlank()) {
                continue;
            }
            byte[] payload = encodePayload(event.data());
            target.republish(renderedTopic, payload, qos, retain);
        }
    }

    public static String renderTemplate(String template, RuleActionEvent event) {
        if (template == null || template.indexOf("${") < 0) {
            return template == null ? "" : template;
        }
        StringBuilder out = new StringBuilder(template.length() + 16);
        int i = 0;
        int len = template.length();
        while (i < len) {
            int start = template.indexOf("${", i);
            if (start < 0) {
                out.append(template, i, len);
                break;
            }
            out.append(template, i, start);
            int end = template.indexOf('}', start + 2);
            if (end < 0) {
                out.append(template, start, len);
                break;
            }
            String key = template.substring(start + 2, end).trim();
            Object val = switch (key) {
                case "topic" -> event.sourceTopic();
                case "clientid", "clientId" -> event.clientId();
                case "ruleid", "ruleId" -> event.ruleId();
                default -> event.data() == null ? null : event.data().get(key);
            };
            if (val != null) {
                out.append(val);
            }
            i = end + 1;
        }
        return out.toString();
    }

    private static byte[] encodePayload(Map<String, Object> data) throws Exception {
        if (data == null || data.isEmpty()) {
            return new byte[0];
        }
        if (data.size() == 1 && data.containsKey("payload")) {
            Object raw = data.get("payload");
            if (raw instanceof String s) {
                return s.getBytes(StandardCharsets.UTF_8);
            }
            if (raw instanceof byte[] bytes) {
                return bytes;
            }
        }
        return RuleEvalContext.OBJECT_MAPPER.writeValueAsBytes(data);
    }

    @FunctionalInterface
    public interface RepublishTarget {
        void republish(String topic, byte[] payload, int qos, boolean retain);
    }
}
