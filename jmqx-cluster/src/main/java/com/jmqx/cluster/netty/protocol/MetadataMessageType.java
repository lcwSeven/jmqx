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

package com.jmqx.cluster.netty.protocol;

/**
 * Metadata transport message type definitions.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public final class MetadataMessageType {
    // Metadata request
    public static final byte SUBMIT_REQUEST = 1;
    // Metadata response
    public static final byte SUBMIT_RESPONSE = 2;
    // Subscribe request
    public static final byte SUBSCRIBE_REQUEST = 3;
    // Event request
    public static final byte EVENT = 4;
    // ACK request
    public static final byte ACK_REQUEST = 5;
    // ACK response
    public static final byte ACK_RESPONSE = 6;
    // Reset request
    public static final byte RESET = 7;
    // Batch metadata submit request
    public static final byte SUBMIT_BATCH_REQUEST = 8;

    private MetadataMessageType() {
    }
}
