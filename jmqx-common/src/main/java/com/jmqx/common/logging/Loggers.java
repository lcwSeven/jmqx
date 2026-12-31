package com.jmqx.common.logging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Unified logging entry point for the project.
 *
 * @author liucaiwen
 * @since 2026-04-13
 */
public final class Loggers {

    private Loggers() {
    }

    public static Logger getLogger(Class<?> type) {
        return LoggerFactory.getLogger(type);
    }
}
