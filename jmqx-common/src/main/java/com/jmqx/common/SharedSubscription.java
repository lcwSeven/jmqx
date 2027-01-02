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

package com.jmqx.common;

/**
 * @author liucaiwen
 * @date 2026/4/6
 */
public final class SharedSubscription {
    private static final String PREFIX = "$share/";

    private SharedSubscription() {
    }

    public static Parsed parse(String topicFilter) {
        if (topicFilter == null || !topicFilter.startsWith(PREFIX)) {
            return null;
        }
        String remaining = topicFilter.substring(PREFIX.length());
        int split = remaining.indexOf('/');
        if (split <= 0 || split == remaining.length() - 1) {
            return null;
        }
        String group = remaining.substring(0, split);
        String realFilter = remaining.substring(split + 1);
        if (group.isBlank() || realFilter.isBlank()) {
            return null;
        }
        return new Parsed(group, realFilter);
    }

    public static String normalizeTopicFilter(String topicFilter) {
        Parsed parsed = parse(topicFilter);
        if (parsed == null) {
            return topicFilter;
        }
        return parsed.topicFilter();
    }

    /**
     * @author liucaiwen
     * @date 2026/4/6
     */
    public record Parsed(String group, String topicFilter) {
    }
}
