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

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * @author liucaiwen
 * @date 2026/4/7
 */
public class MultiMessageBridge implements MessageBridge {
    private static final Logger LOG = Logger.getLogger(MultiMessageBridge.class.getName());
    private final List<MessageBridge> delegates;

    public MultiMessageBridge(List<MessageBridge> delegates) {
        this.delegates = new ArrayList<>(delegates);
    }

    @Override
    public void publish(BridgeMessage message) {
        for (MessageBridge delegate : delegates) {
            try {
                delegate.publish(message);
            } catch (Exception exception) {
                LOG.warning("[BRIDGE] delegate publish failed: " + exception.getMessage());
            }
        }
    }

    @Override
    public void close() {
        for (MessageBridge delegate : delegates) {
            try {
                delegate.close();
            } catch (Exception exception) {
                LOG.warning("[BRIDGE] delegate close failed: " + exception.getMessage());
            }
        }
    }
}
