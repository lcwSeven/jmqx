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
