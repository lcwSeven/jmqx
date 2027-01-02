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

package com.jmqx;

import com.jmqx.auth.BuiltInUserStoreRegistry;
import com.jmqx.common.logging.Loggers;
import org.slf4j.Logger;

import java.util.concurrent.TimeUnit;

/**
 * Process shutdown of a running broker. {@link JmqxApplication} builds the runtime; this class takes it
 * down again in the one order that is safe (see {@link #shutdown}).
 *
 * @author liucaiwen
 */
final class ShutdownCoordinator {
    private static final Logger LOG = Loggers.getLogger(ShutdownCoordinator.class);

    private ShutdownCoordinator() {
    }

    static void register(JmqxApplication.RuntimeComponents runtimeComponents) {
        Thread hook = new Thread(() -> shutdown(runtimeComponents), "jmqx-shutdown");
        Runtime.getRuntime().addShutdownHook(hook);
    }

    /**
     * Stops the runtime so that no component ever touches a dependency that has already been released.
     *
     * <p>Order matters. The control plane goes first, then the network endpoints are stopped and their
     * event loops are awaited, which guarantees every in-flight client callback (and therefore every
     * RocksDB write issued from a protocol thread) has finished before the broker handler, the cluster
     * runtime, the stores and finally the RocksDB engine are released. Each step is isolated so that a
     * failing close cannot skip the remaining ones.</p>
     */
    static void shutdown(JmqxApplication.RuntimeComponents c) {
        long startedAt = System.nanoTime();
        LOG.info("JMQX shutting down");
        // 1. Control plane: no new admin requests, dashboard publications or metric scrapes.
        runShutdownStep("admin panel", c.adminPanelServer()::stop);
        runShutdownStep("metrics registry", () -> {
            if (c.metricsRegistry() != null) {
                c.metricsRegistry().close();
            }
        });
        runShutdownStep("dashboard publisher", c.dashboardPublisher()::shutdownNow);
        // 2. Data plane: close the listeners, then wait until every client channel has been torn down.
        //    The last channelInactive callback is the last protocol callback that may write to storage.
        runShutdownStep("endpoint servers", c.endpointServers()::stopAll);
        // 3. No protocol callback can arrive from here on.
        runShutdownStep("broker handler", c.brokerMessageHandler()::shutdown);
        runShutdownStep("rule engine", () -> {
            if (c.ruleEngine() != null) {
                c.ruleEngine().close();
            }
        });
        runShutdownStep("cluster message dispatcher", () -> JmqxApplication.closeQuietly(c.clusterMessageDispatcherCloser()));
        runShutdownStep("cluster message transport", c.clusterMessageTransport()::stop);
        runShutdownStep("membership heartbeat", () -> {
            if (c.membershipHeartbeatService() != null) {
                c.membershipHeartbeatService().stop();
            }
        });
        runShutdownStep("metadata replicator", c.metadataRuntime().replicator()::stop);
        runShutdownStep("metadata gateway", c.metadataRuntime().gateway()::close);
        // 4. Extensions.
        runShutdownStep("auth provider", c.authProvider()::close);
        runShutdownStep("message bridge", c.messageBridge()::close);
        // 5. Storage: stores, then the async executor (it drains pending writes), then the engine.
        runShutdownStep("retained message store", c.retainedMessageStore()::close);
        runShutdownStep("will message store", c.willMessageStore()::close);
        runShutdownStep("built-in user store", () -> BuiltInUserStoreRegistry.unregister(c.builtInAuthDbPath()));
        runShutdownStep("storage executor", () -> JmqxApplication.closeQuietly(c.storageAsyncExecutorCloser()));
        runShutdownStep("rocksdb engine", () -> JmqxApplication.closeQuietly(c.unifiedRocksDbEngine()));
        LOG.info("JMQX shutdown complete in {} ms", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
    }

    /**
     * Runs one shutdown step, isolating it so a failure cannot abort the remaining cleanup.
     */
    private static void runShutdownStep(String name, Runnable step) {
        long startedAt = System.nanoTime();
        try {
            step.run();
        } catch (Throwable throwable) {
            LOG.warn("Shutdown step '{}' failed: {}", name, throwable.toString());
        }
        LOG.debug("Shutdown step '{}' took {} ms", name, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
    }
}
