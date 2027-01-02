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

package com.jmqx.common.logging;

import org.slf4j.bridge.SLF4JBridgeHandler;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Initializes the logging system and bridges JUL logs to SLF4J.
 *
 * @author liucaiwen
 * @since 2026-04-13
 */
public final class LoggingBootstrap {

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static final String SOFA_MIDDLEWARE_LOG_DISABLE = "sofa.middleware.log.disable";
    private static final String SOFA_LOGBACK_MIDDLEWARE_LOG_DISABLE = "logback.middleware.log.disable";

    private LoggingBootstrap() {
    }

    public static void initialize() {
        if (!INITIALIZED.compareAndSet(false, true)) {
            return;
        }
        setDefaultSystemProperty(SOFA_MIDDLEWARE_LOG_DISABLE, "true");
        setDefaultSystemProperty(SOFA_LOGBACK_MIDDLEWARE_LOG_DISABLE, "true");
        java.util.logging.LogManager.getLogManager().reset();
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
    }

    private static void setDefaultSystemProperty(String key, String value) {
        if (System.getProperty(key) == null) {
            System.setProperty(key, value);
        }
    }
}
