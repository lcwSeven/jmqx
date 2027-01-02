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

import java.util.Locale;

/**
 * Retained store capacity overflow strategy.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public enum RetainedOverflowStrategy {
    // Evict least recently used
    EVICT_LRU,
    // Reject new messages
    REJECT_NEW;

    public static RetainedOverflowStrategy parse(String raw, RetainedOverflowStrategy defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "evict_lru", "evict-lru", "evictlru" -> EVICT_LRU;
            case "reject_new", "reject-new", "rejectnew", "reject" -> REJECT_NEW;
            default -> defaultValue;
        };
    }
}
