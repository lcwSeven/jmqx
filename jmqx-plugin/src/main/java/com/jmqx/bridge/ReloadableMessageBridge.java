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

/**
 * Message bridge wrapper supporting runtime replacement.
 *
 * @author liucaiwen
 * @date 2026/4/14
 */
public class ReloadableMessageBridge implements MessageBridge {
    private volatile MessageBridge delegate;

    public ReloadableMessageBridge(MessageBridge delegate) {
        this.delegate = normalizeDelegate(delegate);
    }

    public void setDelegate(MessageBridge delegate) {
        MessageBridge previous = this.delegate;
        this.delegate = normalizeDelegate(delegate);
        if (previous != null && previous != this.delegate) {
            previous.close();
        }
    }

    @Override
    public void publish(BridgeMessage message) {
        delegate.publish(message);
    }

    @Override
    public void close() {
        MessageBridge current = delegate;
        delegate = MessageBridge.NOOP;
        if (current != null) {
            current.close();
        }
    }

    private static MessageBridge normalizeDelegate(MessageBridge delegate) {
        if (delegate == null) {
            return MessageBridge.NOOP;
        }
        return delegate;
    }
}
