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

    public static boolean hasWildcard(String topicFilter) {
        return topicFilter != null && (topicFilter.indexOf('+') >= 0 || topicFilter.indexOf('#') >= 0);
    }

    public static boolean matches(String filter, String topic) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(topic, "topic");

        if (!hasWildcard(filter)) {
            return filter.equals(topic);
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
