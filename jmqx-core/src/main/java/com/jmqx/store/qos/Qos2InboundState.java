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

package com.jmqx.store.qos;

/**
 * QoS 2 inbound state:
 * WAIT_PUBREL indicates PUBLISH was received and PUBREC sent, awaiting PUBREL from the client;
 * COMPLETED indicates delivery is complete, and duplicate PUBREL only requires resending PUBCOMP.
 *
 * @author liucaiwen
 * @date 2026/4/15
 */
public enum Qos2InboundState {
    WAIT_PUBREL((byte) 0),
    COMPLETED((byte) 1);

    private final byte code;

    Qos2InboundState(byte code) {
        this.code = code;
    }

    public byte code() {
        return code;
    }

    public static Qos2InboundState fromCode(byte code) {
        for (Qos2InboundState value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return WAIT_PUBREL;
    }
}
