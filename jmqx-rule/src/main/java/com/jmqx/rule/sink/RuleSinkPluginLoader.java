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

package com.jmqx.rule.sink;

import com.jmqx.spi.RuleSinkPlugin;
import com.jmqx.spi.SpiRuleSink;

import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Loads custom {@link RuleSinkPlugin} implementations via {@link ServiceLoader} and wraps them
 * in {@link SpiRuleSinkAdapter}.
 */
public final class RuleSinkPluginLoader {
    private static final Logger LOG = Logger.getLogger(RuleSinkPluginLoader.class.getName());

    private RuleSinkPluginLoader() {
    }

    public static Optional<RuleSink> load(String type, String sinkId, Map<String, Object> config) {
        return load(type, sinkId, config, Thread.currentThread().getContextClassLoader());
    }

    public static Optional<RuleSink> load(
        String type,
        String sinkId,
        Map<String, Object> config,
        ClassLoader classLoader
    ) {
        if (type == null || type.isBlank()) {
            return Optional.empty();
        }
        String normalizedType = type.trim();
        ClassLoader resolvedLoader = classLoader != null ? classLoader : RuleSinkPluginLoader.class.getClassLoader();
        Map<String, Object> safeConfig = config == null ? Map.of() : config;
        try {
            ServiceLoader<RuleSinkPlugin> loader = ServiceLoader.load(RuleSinkPlugin.class, resolvedLoader);
            for (ServiceLoader.Provider<RuleSinkPlugin> provider : loader.stream().toList()) {
                RuleSinkPlugin plugin;
                try {
                    plugin = provider.get();
                } catch (ServiceConfigurationError | RuntimeException ex) {
                    LOG.log(Level.WARNING, "[RULE][SPI] failed to load RuleSinkPlugin provider " + provider.type().getName(), ex);
                    continue;
                }
                if (plugin == null || plugin.type() == null) {
                    continue;
                }
                if (!normalizedType.equalsIgnoreCase(plugin.type().trim())) {
                    continue;
                }
                SpiRuleSink spiSink = plugin.create(sinkId, safeConfig);
                if (spiSink == null) {
                    LOG.warning("[RULE][SPI] plugin returned null sink for type=" + normalizedType);
                    return Optional.empty();
                }
                return Optional.of(new SpiRuleSinkAdapter(spiSink));
            }
        } catch (ServiceConfigurationError ex) {
            LOG.log(Level.WARNING, "[RULE][SPI] failed to scan RuleSinkPlugin providers", ex);
        }
        return Optional.empty();
    }
}
