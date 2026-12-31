package com.jmqx.rule.sql;

import com.jmqx.rule.RuleEvalContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiled EMQX-style SQL rule.
 */
public record CompiledRuleSql(
    String rawSql,
    List<SelectItem> selectItems,
    List<String> fromTopicFilters,
    SqlExpr whereExpr
) {
    /**
     * Evaluates the {@code WHERE} filter and {@code SELECT} projection against the message context.
     * Returns {@code null} when the rule does not match.
     */
    public Map<String, Object> evaluate(RuleEvalContext ctx) {
        if (whereExpr != null && !whereExpr.evalBool(ctx)) {
            return null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (SelectItem item : selectItems) {
            if (item.wildcard()) {
                result.putAll(ctx.expandWildcard());
            } else {
                result.put(item.alias(), item.expr().eval(ctx));
            }
        }
        return result;
    }
}
