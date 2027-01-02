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

import java.util.Map;

/**
 * Service Provider Interface for custom external message bridges discovered via {@link java.util.ServiceLoader}.
 */
public interface MessageBridgePlugin {
    /**
     * Case-insensitive bridge type identifier referenced in {@code jmqx.bridge.types}.
     */
    String type();

    /**
     * Instantiates a bridge using the merged bridge configuration map.
     */
    SpiMessageBridge create(Map<String, String> properties);
}
