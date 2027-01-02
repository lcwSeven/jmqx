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

package com.jmqx.bridge;

import com.jmqx.spi.MessageBridgePlugin;
import com.jmqx.spi.SpiBridgeMessage;
import com.jmqx.spi.SpiMessageBridge;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Test SPI bridge implementation registered via {@code META-INF/services}.
 */
public final class TestSpiMessageBridgePlugin implements MessageBridgePlugin {
    static final List<SpiBridgeMessage> MESSAGES = new CopyOnWriteArrayList<>();
    static final AtomicBoolean CLOSED = new AtomicBoolean(false);
    static volatile Map<String, String> lastProperties = Map.of();

    static void reset() {
        MESSAGES.clear();
        CLOSED.set(false);
        lastProperties = Map.of();
    }

    @Override
    public String type() {
        return "spi-memory";
    }

    @Override
    public SpiMessageBridge create(Map<String, String> properties) {
        lastProperties = Map.copyOf(properties);
        return new SpiMessageBridge() {
            @Override
            public void publish(SpiBridgeMessage message) {
                MESSAGES.add(message);
            }

            @Override
            public void close() {
                CLOSED.set(true);
            }
        };
    }
}
