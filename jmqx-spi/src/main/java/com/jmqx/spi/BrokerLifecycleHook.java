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

/**
 * Public lifecycle hook SPI discovered via {@link java.util.ServiceLoader} or registered programmatically.
 * Implementations execute on the broker event loop or caller thread and should return quickly without blocking.
 */
public interface BrokerLifecycleHook extends AutoCloseable {
    /**
     * Human-readable hook identifier used for logging and deterministic ordering ties.
     */
    default String name() {
        return getClass().getSimpleName();
    }

    /**
     * Execution order priority. Lower values run before higher values.
     */
    default int order() {
        return 0;
    }

    default void onClientConnected(ClientConnectedEvent event) {
    }

    default void onClientDisconnected(ClientDisconnectedEvent event) {
    }

    default void onMessagePublished(MessagePublishedEvent event) {
    }

    @Override
    default void close() {
    }
}
