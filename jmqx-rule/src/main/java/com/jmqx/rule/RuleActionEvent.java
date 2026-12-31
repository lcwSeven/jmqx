package com.jmqx.rule;

import java.util.Map;

/**
 * 规则命中后投递给各隔离 Sink 的动作事件。
 */
public record RuleActionEvent(
    String ruleId,
    String sourceTopic,
    String clientId,
    Map<String, Object> data,
    long matchedAtMs
) {
}
