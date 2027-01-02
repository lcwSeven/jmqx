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

package com.jmqx.rule;

import java.util.Collections;
import java.util.Map;

/**
 * Message event model passed into the rule engine.
 */
public record RuleMessage(
    String clientId,
    String username,
    String topic,
    byte[] payloadBytes,
    int qos,
    boolean retain,
    long timestampMs,
    Map<String, String> userProperties
) {
    public RuleMessage {
        payloadBytes = payloadBytes == null ? new byte[0] : payloadBytes;
        userProperties = userProperties == null ? Collections.emptyMap() : userProperties;
    }
}
