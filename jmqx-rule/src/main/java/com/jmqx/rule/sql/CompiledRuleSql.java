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

package com.jmqx.rule.sql;

import com.jmqx.rule.RuleEvalContext;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiled SQL rule.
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
