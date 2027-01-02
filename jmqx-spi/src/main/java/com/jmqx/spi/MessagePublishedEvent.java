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
 * Immutable event emitted when an authorized MQTT PUBLISH is processed by the broker.
 * The payload byte array is defensively copied on construction and access so hooks cannot mutate shared state.
 */
public record MessagePublishedEvent(
    String clientId,
    String username,
    String topic,
    byte[] payload,
    int qos,
    boolean retain,
    long publishedAtMs
) {
    private static final byte[] EMPTY_PAYLOAD = new byte[0];

    public MessagePublishedEvent {
        payload = (payload == null || payload.length == 0) ? EMPTY_PAYLOAD : payload.clone();
    }

    @Override
    public byte[] payload() {
        return payload.length == 0 ? EMPTY_PAYLOAD : payload.clone();
    }
}
