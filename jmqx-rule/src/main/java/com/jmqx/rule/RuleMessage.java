package com.jmqx.rule;

import java.util.Collections;
import java.util.Map;

/**
 * 传入规则引擎的消息事件模型。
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
