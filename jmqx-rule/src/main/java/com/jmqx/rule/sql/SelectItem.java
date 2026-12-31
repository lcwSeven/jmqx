package com.jmqx.rule.sql;

/**
 * SQL SELECT projection item.
 */
public record SelectItem(SqlExpr expr, String alias, boolean wildcard) {
    public static SelectItem star() {
        return new SelectItem(null, "*", true);
    }
}
