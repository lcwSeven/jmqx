package com.jmqx.rule.sql;

/**
 * SQL 规则语法或编译异常。
 */
public final class RuleSqlException extends RuntimeException {
    private final int position;

    public RuleSqlException(String message, int position) {
        super(message + " (at pos " + position + ")");
        this.position = position;
    }

    public int position() {
        return position;
    }
}
