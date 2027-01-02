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

package com.jmqx.broker.core;

/**
 * Cached Will message registered at connect time (supports MQTT 5.0 delay interval and message expiry).
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public record WillMessage(
        String topic,
        byte[] payload,
        int qos,
        boolean retain,
        long willDelayIntervalSeconds,
        long messageExpiryIntervalSeconds
) {
    public WillMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L, 0L);
    }
}
