package com.jmqx.rule;

import java.util.Map;

/**
 * Action event dispatched to isolated sinks after a rule matches.
 */
public record RuleActionEvent(
    String ruleId,
    String sourceTopic,
    String clientId,
    Map<String, Object> data,
    long matchedAtMs
) {
}
