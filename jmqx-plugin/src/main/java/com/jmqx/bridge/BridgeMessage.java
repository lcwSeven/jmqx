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
 * @author liucaiwen
 * @date 2026/4/7
 */
public class BridgeMessage {
    private final String clientId;
    private final String topic;
    private final byte[] payload;
    private final int qos;
    private final boolean retain;
    private final long publishedAt;

    public BridgeMessage(String clientId, String topic, byte[] payload, int qos, boolean retain, long publishedAt) {
        this.clientId = clientId;
        this.topic = topic;
        this.payload = payload;
        this.qos = qos;
        this.retain = retain;
        this.publishedAt = publishedAt;
    }

    public String clientId() {
        return clientId;
    }

    public String topic() {
        return topic;
    }

    public byte[] payload() {
        return payload;
    }

    public int qos() {
        return qos;
    }

    public boolean retain() {
        return retain;
    }

    public long publishedAt() {
        return publishedAt;
    }
}
