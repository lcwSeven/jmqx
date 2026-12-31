package com.jmqx.rule.sql;

/**
 * SQL SELECT 投影项。
 */
public record SelectItem(SqlExpr expr, String alias, boolean wildcard) {
    public static SelectItem star() {
        return new SelectItem(null, "*", true);
    }
}
