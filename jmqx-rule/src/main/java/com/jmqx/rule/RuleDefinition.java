package com.jmqx.rule;

import com.jmqx.rule.sink.RuleSink;

import java.util.List;

/**
 * Rule definition.
 */
public record RuleDefinition(
    String id,
    String sql,
    boolean enabled,
    List<RuleSink> sinks
) {
    public RuleDefinition {
        sinks = sinks == null ? List.of() : List.copyOf(sinks);
    }
}
