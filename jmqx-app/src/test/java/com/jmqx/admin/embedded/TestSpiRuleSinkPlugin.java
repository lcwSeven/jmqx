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

package com.jmqx.admin.embedded;

import com.jmqx.spi.RuleSinkPlugin;
import com.jmqx.spi.SpiRuleActionEvent;
import com.jmqx.spi.SpiRuleSink;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Test SPI rule sink implementation registered via {@code META-INF/services}.
 */
public final class TestSpiRuleSinkPlugin implements RuleSinkPlugin {
    static final List<SpiRuleActionEvent> EVENTS = new CopyOnWriteArrayList<>();
    static final AtomicBoolean CLOSED = new AtomicBoolean(false);
    static volatile Map<String, Object> lastConfig = Map.of();
    static volatile CountDownLatch latch = new CountDownLatch(1);

    static void reset(int expectedEvents) {
        EVENTS.clear();
        CLOSED.set(false);
        lastConfig = Map.of();
        latch = new CountDownLatch(expectedEvents);
    }

    @Override
    public String type() {
        return "spi-capture";
    }

    @Override
    public SpiRuleSink create(String sinkId, Map<String, Object> config) {
        lastConfig = Map.copyOf(config);
        return new SpiRuleSink() {
            @Override
            public String id() {
                return sinkId;
            }

            @Override
            public String type() {
                return "spi-capture";
            }

            @Override
            public void writeBatch(List<SpiRuleActionEvent> batch) {
                EVENTS.addAll(batch);
                for (int i = 0; i < batch.size(); i++) {
                    latch.countDown();
                }
            }

            @Override
            public void close() {
                CLOSED.set(true);
            }
        };
    }
}
