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

import java.util.Objects;

/**
 * Zero-allocation MQTT topic filter matcher.
 *
 * @author liucaiwen
 * @date 2026/4/2
 */
public final class TopicMatcher {
    private TopicMatcher() {
    }

    /** True for the filters {@code #} and {@code +/...}: those must not match {@code $}-prefixed topics. */
    public static boolean startsWithLeadingWildcard(String topicFilter) {
        if (topicFilter == null || topicFilter.isEmpty()) {
            return false;
        }
        char first = topicFilter.charAt(0);
        return (first == '#' || first == '+') && (topicFilter.length() == 1 || topicFilter.charAt(1) == '/');
    }

    /** True for topic names reserved by the server, e.g. {@code $SYS/...} (MQTT-4.7.2-1). */
    public static boolean startsWithDollar(String topic) {
        return topic != null && !topic.isEmpty() && topic.charAt(0) == '$';
    }

    public static boolean hasWildcard(String topicFilter) {
        return topicFilter != null && (topicFilter.indexOf('+') >= 0 || topicFilter.indexOf('#') >= 0);
    }

    public static boolean matches(String filter, String topic) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(topic, "topic");

        if (!hasWildcard(filter)) {
            return filter.equals(topic);
        }
        // MQTT-4.7.2-1: a wildcard at the first level (# or +) never matches a topic that starts with '$'.
        if (startsWithDollar(topic) && startsWithLeadingWildcard(filter)) {
            return false;
        }

        int fLen = filter.length();
        int tLen = topic.length();
        int fStart = 0;
        int tStart = 0;

        while (true) {
            int fSlash = filter.indexOf('/', fStart);
            boolean fHasMore = fSlash >= 0;
            int fEnd = fHasMore ? fSlash : fLen;
            int fSegLen = fEnd - fStart;

            if (fSegLen == 1 && filter.charAt(fStart) == '#') {
                return !fHasMore;
            }
            if (tStart > tLen) {
                return false;
            }

            int tSlash = topic.indexOf('/', tStart);
            boolean tHasMore = tSlash >= 0;
            int tEnd = tHasMore ? tSlash : tLen;
            int tSegLen = tEnd - tStart;

            if (!(fSegLen == 1 && filter.charAt(fStart) == '+')) {
                if (fSegLen != tSegLen || !filter.regionMatches(fStart, topic, tStart, fSegLen)) {
                    return false;
                }
            }

            if (!fHasMore && !tHasMore) {
                return true;
            }
            if (!fHasMore) {
                return false;
            }
            fStart = fSlash + 1;
            tStart = tHasMore ? tSlash + 1 : tLen + 1;
        }
    }
}
