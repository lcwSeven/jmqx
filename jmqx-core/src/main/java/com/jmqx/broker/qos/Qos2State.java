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

package com.jmqx.broker.qos;

/**
 * Outbound QoS 2 message state machine phase.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public enum Qos2State {
    WAIT_PUBREC(1),
    WAIT_PUBCOMP(2);

    private final int code;

    Qos2State(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static Qos2State fromCode(int code) {
        if (code == WAIT_PUBCOMP.code) {
            return WAIT_PUBCOMP;
        }
        return WAIT_PUBREC;
    }
}
