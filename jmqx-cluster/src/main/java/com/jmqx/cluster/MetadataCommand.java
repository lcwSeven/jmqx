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

package com.jmqx.cluster;

/**
 * Metadata write command model.
 * REPLICANT nodes wrap metadata operations such as subscription routing into this command and send it to CORE.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public record MetadataCommand(
    String namespace,
    String operation,
    String key,
    String value,
    String sourceNodeId
) {
}
