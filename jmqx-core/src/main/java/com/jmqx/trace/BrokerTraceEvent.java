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

package com.jmqx.trace;

import java.time.Instant;

/**
 * Immutable broker trace event captured by an active {@link LogTraceRule}.
 */
public record BrokerTraceEvent(
    long timestampMs,
    String level,
    String event,
    String clientId,
    String clientIp,
    String username,
    String topic,
    int qos,
    boolean retain,
    int payloadSize,
    String payloadPreview,
    String detail
) {
    /**
     * Formats this event as a single human-readable diagnostic log line.
     */
    public String formatLine() {
        StringBuilder sb = new StringBuilder(160);
        sb.append(Instant.ofEpochMilli(timestampMs));
        sb.append(" [").append(safe(level, "INFO")).append("] ");
        sb.append('[').append(safe(event, "event")).append(']');
        if (notBlank(clientId)) {
            sb.append(" clientId=").append(clientId);
        }
        if (notBlank(clientIp)) {
            sb.append(" ip=").append(clientIp);
        }
        if (notBlank(username)) {
            sb.append(" username=").append(username);
        }
        if (notBlank(topic)) {
            sb.append(" topic=").append(topic);
            sb.append(" qos=").append(qos);
            if (retain) {
                sb.append(" retain=true");
            }
        }
        if (payloadSize > 0) {
            sb.append(" payloadSize=").append(payloadSize);
        }
        if (notBlank(payloadPreview)) {
            sb.append(" payload=").append(payloadPreview);
        }
        if (notBlank(detail)) {
            sb.append(" ").append(detail);
        }
        return sb.toString();
    }

    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
