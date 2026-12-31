package com.jmqx.rule.sql;

import com.jmqx.rule.RuleEvalContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 编译完成的 EMQX 风格 SQL 规则。
 */
public record CompiledRuleSql(
    String rawSql,
    List<SelectItem> selectItems,
    List<String> fromTopicFilters,
    SqlExpr whereExpr
) {
    /**
     * 对消息上下文执行 {@code WHERE} 过滤与 {@code SELECT} 投影。
     * 未命中时返回 {@code null}。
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
