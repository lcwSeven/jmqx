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
 * Service Provider Interface for custom SQL rule engine sinks discovered via {@link java.util.ServiceLoader}.
 */
public interface RuleSinkPlugin {
    /**
     * Case-insensitive sink type identifier referenced in rule JSON definitions.
     */
    String type();

    /**
     * Creates a sink instance for the given sink identifier and raw JSON configuration map.
     */
    SpiRuleSink create(String sinkId, Map<String, Object> config);
}
