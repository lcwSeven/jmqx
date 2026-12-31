package com.jmqx.rule.sql;

/**
 * SQL rule syntax or compilation exception.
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
