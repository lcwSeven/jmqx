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

package com.jmqx.protocol;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runtime blacklist implementation.
 *
 * @author liucaiwen
 * @since 2026-04-13
 */
public class RuntimeClientBlacklist implements ClientBlacklist {

    private final Set<String> blockedClientIds = ConcurrentHashMap.newKeySet();
    private final Set<String> blockedIps = ConcurrentHashMap.newKeySet();

    @Override
    public boolean isBlocked(String clientId, String clientIp) {
        return blockedClientIds.contains(normalize(clientId)) || blockedIps.contains(normalize(clientIp));
    }

    @Override
    public void upsert(String type, String value) {
        String normalizedType = normalizeType(type);
        String normalizedValue = normalize(value);
        if (normalizedValue.isBlank()) {
            return;
        }
        if (TYPE_IP.equals(normalizedType)) {
            blockedIps.add(normalizedValue);
            return;
        }
        blockedClientIds.add(normalizedValue);
    }

    @Override
    public void remove(String type, String value) {
        String normalizedType = normalizeType(type);
        String normalizedValue = normalize(value);
        if (normalizedValue.isBlank()) {
            return;
        }
        if (TYPE_IP.equals(normalizedType)) {
            blockedIps.remove(normalizedValue);
            return;
        }
        blockedClientIds.remove(normalizedValue);
    }

    private static String normalizeType(String type) {
        return TYPE_IP.equalsIgnoreCase(normalize(type)) ? TYPE_IP : TYPE_CLIENT_ID;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
