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

package com.jmqx.spi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-safe registry for {@link BrokerLifecycleHook} instances.
 *
 * <p>Hooks are sorted by {@link BrokerLifecycleHook#order()} then {@link BrokerLifecycleHook#name()}.
 * Every hook invocation is isolated so an exception thrown by one plugin never breaks the broker
 * hot path or prevents subsequent hooks from running.</p>
 */
public final class BrokerHookRegistry implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(BrokerHookRegistry.class.getName());
    private static final Comparator<BrokerLifecycleHook> HOOK_ORDER = Comparator
        .comparingInt(BrokerLifecycleHook::order)
        .thenComparing(hook -> hook.name() == null ? "" : hook.name());

    private final CopyOnWriteArrayList<BrokerLifecycleHook> hooks = new CopyOnWriteArrayList<>();

    private BrokerHookRegistry() {
    }

    public static BrokerHookRegistry empty() {
        return new BrokerHookRegistry();
    }

    public static BrokerHookRegistry loadFromServiceLoader() {
        return loadFromServiceLoader(Thread.currentThread().getContextClassLoader());
    }

    public static BrokerHookRegistry loadFromServiceLoader(ClassLoader classLoader) {
        BrokerHookRegistry registry = new BrokerHookRegistry();
        ClassLoader resolvedLoader = classLoader != null ? classLoader : BrokerHookRegistry.class.getClassLoader();
        List<BrokerLifecycleHook> loaded = new ArrayList<>();
        try {
            ServiceLoader<BrokerLifecycleHook> loader = ServiceLoader.load(BrokerLifecycleHook.class, resolvedLoader);
            for (ServiceLoader.Provider<BrokerLifecycleHook> provider : loader.stream().toList()) {
                try {
                    BrokerLifecycleHook hook = provider.get();
                    if (hook != null) {
                        loaded.add(hook);
                    }
                } catch (ServiceConfigurationError | RuntimeException ex) {
                    LOG.log(Level.WARNING, "[SPI] failed to load BrokerLifecycleHook provider: " + provider.type().getName(), ex);
                }
            }
        } catch (ServiceConfigurationError ex) {
            LOG.log(Level.WARNING, "[SPI] failed to scan BrokerLifecycleHook providers", ex);
        }
        if (!loaded.isEmpty()) {
            loaded.sort(HOOK_ORDER);
            registry.hooks.addAll(loaded);
            LOG.info(() -> "[SPI] loaded " + loaded.size() + " BrokerLifecycleHook provider(s)");
        }
        return registry;
    }

    public synchronized void register(BrokerLifecycleHook hook) {
        Objects.requireNonNull(hook, "hook");
        List<BrokerLifecycleHook> updated = new ArrayList<>(hooks);
        updated.add(hook);
        updated.sort(HOOK_ORDER);
        hooks.clear();
        hooks.addAll(updated);
    }

    public synchronized boolean unregister(BrokerLifecycleHook hook) {
        if (hook == null) {
            return false;
        }
        return hooks.remove(hook);
    }

    public List<BrokerLifecycleHook> hooks() {
        return Collections.unmodifiableList(new ArrayList<>(hooks));
    }

    public boolean isEmpty() {
        return hooks.isEmpty();
    }

    public void fireClientConnected(ClientConnectedEvent event) {
        if (hooks.isEmpty() || event == null) {
            return;
        }
        for (BrokerLifecycleHook hook : hooks) {
            try {
                hook.onClientConnected(event);
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[SPI] hook onClientConnected failed: " + hook.name(), throwable);
            }
        }
    }

    public void fireClientDisconnected(ClientDisconnectedEvent event) {
        if (hooks.isEmpty() || event == null) {
            return;
        }
        for (BrokerLifecycleHook hook : hooks) {
            try {
                hook.onClientDisconnected(event);
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[SPI] hook onClientDisconnected failed: " + hook.name(), throwable);
            }
        }
    }

    public void fireMessagePublished(MessagePublishedEvent event) {
        if (hooks.isEmpty() || event == null) {
            return;
        }
        for (BrokerLifecycleHook hook : hooks) {
            try {
                hook.onMessagePublished(event);
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[SPI] hook onMessagePublished failed: " + hook.name(), throwable);
            }
        }
    }

    @Override
    public void close() {
        for (BrokerLifecycleHook hook : hooks) {
            try {
                hook.close();
            } catch (Throwable throwable) {
                LOG.log(Level.WARNING, "[SPI] hook close failed: " + hook.name(), throwable);
            }
        }
    }
}
