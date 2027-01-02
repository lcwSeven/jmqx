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

package com.jmqx.rule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Rule evaluation context (lazily parses the JSON payload once, only when SQL references {@code payload.*} or {@code SELECT *}).
 */
public final class RuleEvalContext {
    public static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final RuleMessage message;
    private String payloadString;
    private boolean jsonParsed;
    private JsonNode jsonRoot;

    public RuleEvalContext(RuleMessage message) {
        this.message = message;
    }

    public RuleMessage message() {
        return message;
    }

    public String payloadString() {
        if (payloadString == null) {
            payloadString = new String(message.payloadBytes(), StandardCharsets.UTF_8);
        }
        return payloadString;
    }

    public JsonNode jsonPayload() {
        if (!jsonParsed) {
            jsonParsed = true;
            byte[] bytes = message.payloadBytes();
            if (bytes.length > 0) {
                try {
                    jsonRoot = OBJECT_MAPPER.readTree(bytes);
                } catch (Exception ignored) {
                    jsonRoot = null;
                }
            }
        }
        return jsonRoot;
    }

    public Object resolveField(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        return switch (path) {
            case "clientid", "clientId" -> message.clientId();
            case "username" -> message.username();
            case "topic" -> message.topic();
            case "qos" -> message.qos();
            case "retain" -> message.retain();
            case "timestamp" -> message.timestampMs();
            case "payload" -> {
                JsonNode node = jsonPayload();
                yield (node != null && (node.isObject() || node.isArray())) ? jsonToJava(node) : payloadString();
            }
            case "headers", "user_properties" -> message.userProperties();
            default -> {
                if (path.startsWith("payload.")) {
                    yield resolveJsonPath(path.substring("payload.".length()));
                }
                if (path.startsWith("headers.")) {
                    yield message.userProperties().get(path.substring("headers.".length()));
                }
                if (path.startsWith("user_properties.")) {
                    yield message.userProperties().get(path.substring("user_properties.".length()));
                }
                yield resolveJsonPath(path);
            }
        };
    }

    public Map<String, Object> expandWildcard() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("clientid", message.clientId());
        out.put("username", message.username());
        out.put("topic", message.topic());
        out.put("qos", message.qos());
        out.put("retain", message.retain());
        out.put("timestamp", message.timestampMs());
        JsonNode root = jsonPayload();
        if (root != null && root.isObject()) {
            out.put("payload", jsonToJava(root));
        } else {
            out.put("payload", payloadString());
        }
        if (!message.userProperties().isEmpty()) {
            out.put("user_properties", message.userProperties());
        }
        return out;
    }

    private Object resolveJsonPath(String path) {
        JsonNode node = jsonPayload();
        if (node == null) {
            return null;
        }
        int start = 0;
        while (node != null && !node.isMissingNode() && !node.isNull()) {
            int dot = path.indexOf('.', start);
            String segment = dot < 0 ? path.substring(start) : path.substring(start, dot);
            if (node.isObject()) {
                node = node.get(segment);
            } else if (node.isArray()) {
                try {
                    node = node.get(Integer.parseInt(segment));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            } else {
                return null;
            }
            if (dot < 0) {
                break;
            }
            start = dot + 1;
        }
        return jsonToJava(node);
    }

    public static Object jsonToJava(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isIntegralNumber()) {
            return node.longValue();
        }
        if (node.isFloatingPointNumber()) {
            return node.doubleValue();
        }
        if (node.isTextual()) {
            return node.textValue();
        }
        if (node.isArray()) {
            java.util.List<Object> list = new java.util.ArrayList<>(node.size());
            for (JsonNode child : node) {
                list.add(jsonToJava(child));
            }
            return list;
        }
        if (node.isObject()) {
            Map<String, Object> map = new LinkedHashMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                map.put(entry.getKey(), jsonToJava(entry.getValue()));
            }
            return map;
        }
        return node.asText();
    }
}
