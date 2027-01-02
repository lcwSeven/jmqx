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

package com.jmqx.auth;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;

/**
 * Auth provider assembly factory.
 * Supports built-in plugins, SPI extensions, chained authentication, and unified cache wrapping.
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public final class AuthProviderFactory {
    private static final java.util.logging.Logger LOG = java.util.logging.Logger.getLogger(AuthProviderFactory.class.getName());

    private AuthProviderFactory() {
    }

    public static AuthProvider create(AuthProperties properties) {
        Map<String, AuthProviderPlugin> plugins = new HashMap<>();
        registerBuiltins(plugins);
        loadExtensions(plugins);

        // Build the underlying provider first, then wrap it with caching as needed to avoid duplicating cache logic in every plugin.
        AuthProvider delegate = createDelegate(properties, plugins);
        if (properties.getCacheMillis() <= 0) {
            return delegate;
        }
        return new CachedAuthProvider(delegate, properties.getCacheMillis());
    }

    private static AuthProvider createDelegate(
        AuthProperties properties,
        Map<String, AuthProviderPlugin> plugins
    ) {
        List<String> chainTypes = parseChain(properties.getChain());
        if (chainTypes.isEmpty()) {
            LOG.warning("[AUTH] jmqx.auth.chain is empty: every client will be authenticated (allow all)");
            return plugins.get("allow_all").create(properties);
        }
        List<AuthProviderPlugin> chainPlugins = new ArrayList<>(chainTypes.size());
        for (String chainType : chainTypes) {
            AuthProviderPlugin plugin = plugins.get(chainType);
            if (plugin == null) {
                // A misspelled type used to be skipped silently, and a chain made only of unknown
                // types degraded to allow-all without any notice: an auth bypass by typo.
                throw new IllegalArgumentException("Unknown auth provider type '" + chainType
                    + "' in jmqx.auth.chain (known types: " + new java.util.TreeSet<>(plugins.keySet()) + ")");
            }
            chainPlugins.add(plugin);
        }
        // Every type is validated before any provider is built, so nothing is half-constructed on failure.
        List<AuthProvider> chain = new ArrayList<>(chainPlugins.size());
        for (AuthProviderPlugin plugin : chainPlugins) {
            chain.add(plugin.create(properties));
        }
        return new ChainedAuthProvider(chain);
    }

    private static List<String> parseChain(String chainRaw) {
        List<String> result = new ArrayList<>();
        if (chainRaw == null || chainRaw.isBlank()) {
            return result;
        }
        String[] values = chainRaw.split(",");
        for (String value : values) {
            String normalized = normalizeChainType(value);
            if (!normalized.isBlank()) {
                result.add(normalized);
            }
        }
        return result;
    }

    private static void registerBuiltins(Map<String, AuthProviderPlugin> plugins) {
        plugins.put("allow_all", new AllowAllPlugin());
        plugins.put("built_in_database", new BuiltInDatabasePlugin());
        plugins.put("http", new HttpPlugin());
        plugins.put("redis", new RedisPlugin());
        plugins.put("mysql", new MysqlPlugin());
        plugins.put("postgresql", new PostgresqlPlugin());
    }

    private static void loadExtensions(Map<String, AuthProviderPlugin> plugins) {
        ServiceLoader<AuthProviderPlugin> loader = ServiceLoader.load(AuthProviderPlugin.class);
        for (AuthProviderPlugin plugin : loader) {
            plugins.put(normalizeChainType(plugin.type()), plugin);
        }
    }

    private static String normalizeChainType(String type) {
        if (type == null) {
            return "";
        }
        return type.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * @author liucaiwen
     * @date 2026/4/4
     */
    private static class AllowAllPlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "allow_all";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return new AllowAllAuthProvider();
        }
    }

    private static class BuiltInDatabasePlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "built_in_database";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return new BuiltInDatabaseAuthProvider(properties);
        }
    }

    private static class HttpPlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "http";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return new HttpAuthProvider(properties);
        }
    }



    private static class RedisPlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "redis";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return new RedisAuthProvider(properties);
        }
    }

    private static class MysqlPlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "mysql";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return JdbcAuthProvider.mysql(properties);
        }
    }

    private static class PostgresqlPlugin implements AuthProviderPlugin {
        @Override
        public String type() {
            return "postgresql";
        }

        @Override
        public AuthProvider create(AuthProperties properties) {
            return JdbcAuthProvider.postgresql(properties);
        }
    }
}
