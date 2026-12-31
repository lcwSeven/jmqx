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
