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

package com.jmqx.store.retained;

/**
 * Retained message entity.
 *
 * @param topic      message topic
 * @param payload    message payload
 * @param qos        QoS level
 * @param retain     retain flag
 * @param expireAtMs expiration timestamp in milliseconds (0 means never expires)
 * @author liucaiwen
 * @date 2026/4/2
 */
public record RetainedMessage(String topic,
                              byte[] payload,
                              int qos,
                              boolean retain,
                              long expireAtMs) {
    public RetainedMessage(String topic, byte[] payload, int qos, boolean retain) {
        this(topic, payload, qos, retain, 0L);
    }

    public boolean isExpired(long nowMs) {
        return expireAtMs > 0L && nowMs >= expireAtMs;
    }
}
