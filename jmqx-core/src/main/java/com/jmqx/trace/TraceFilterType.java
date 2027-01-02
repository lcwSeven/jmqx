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

package com.jmqx.trace;

import java.util.Locale;

/**
 * Filter dimension supported by a broker log trace rule.
 */
public enum TraceFilterType {
    CLIENT_ID("clientid"),
    TOPIC("topic"),
    IP_ADDRESS("ip_address"),
    USERNAME("username");

    private final String wireValue;

    TraceFilterType(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static TraceFilterType from(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("trace filter type is required");
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "clientid", "client_id", "client" -> CLIENT_ID;
            case "topic" -> TOPIC;
            case "ip_address", "ip", "ipaddress" -> IP_ADDRESS;
            case "username", "user" -> USERNAME;
            default -> throw new IllegalArgumentException("unsupported trace filter type: " + raw);
        };
    }
}
