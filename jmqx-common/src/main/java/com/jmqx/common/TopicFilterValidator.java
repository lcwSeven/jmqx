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
 * MQTT 4.7 topic (filter) syntax checks.
 *
 * <ul>
 *   <li>A topic filter is at least one character long and contains no wildcard except a {@code +} that
 *       occupies a whole level and a {@code #} that occupies the whole last level [MQTT-4.7.3].</li>
 *   <li>A shared subscription is {@code $share/{ShareName}/{filter}}; the share name is non-empty and contains
 *       neither {@code /}, {@code +} nor {@code #} [MQTT-4.8.2].</li>
 * </ul>
 *
 * @author liucaiwen
 */
public final class TopicFilterValidator {
    private static final String SHARE_PREFIX = "$share/";

    private TopicFilterValidator() {
    }

    /** Validity of a SUBSCRIBE filter, shared or not. */
    public enum Result {
        OK,
        EMPTY,
        BAD_WILDCARD,
        BAD_SHARE_NAME,
        BAD_SHARE_FILTER
    }

    public static Result validateSubscriptionFilter(String filter) {
        if (filter == null || filter.isEmpty()) {
            return Result.EMPTY;
        }
        if (filter.indexOf('\u0000') >= 0) {
            return Result.BAD_WILDCARD;
        }
        if (!filter.startsWith(SHARE_PREFIX)) {
            return isValidTopicFilter(filter) ? Result.OK : Result.BAD_WILDCARD;
        }
        String remaining = filter.substring(SHARE_PREFIX.length());
        int split = remaining.indexOf('/');
        if (split <= 0 || split == remaining.length() - 1) {
            return Result.BAD_SHARE_NAME;
        }
        String shareName = remaining.substring(0, split);
        String realFilter = remaining.substring(split + 1);
        if (shareName.indexOf('/') >= 0 || shareName.indexOf('+') >= 0 || shareName.indexOf('#') >= 0) {
            return Result.BAD_SHARE_NAME;
        }
        if (realFilter.startsWith(SHARE_PREFIX) || !isValidTopicFilter(realFilter)) {
            return Result.BAD_SHARE_FILTER;
        }
        return Result.OK;
    }

    public static boolean isValidSubscriptionFilter(String filter) {
        return validateSubscriptionFilter(filter) == Result.OK;
    }

    /** A filter without the {@code $share} prefix (what a shared subscription resolves to). */
    public static boolean isValidTopicFilter(String filter) {
        if (filter == null || filter.isEmpty()) {
            return false;
        }
        int levelStart = 0;
        int length = filter.length();
        while (true) {
            int slash = filter.indexOf('/', levelStart);
            int levelEnd = slash < 0 ? length : slash;
            int levelLength = levelEnd - levelStart;
            if (levelLength > 1) {
                // A level longer than one character may not contain a wildcard at all.
                for (int i = levelStart; i < levelEnd; i++) {
                    char c = filter.charAt(i);
                    if (c == '+' || c == '#') {
                        return false;
                    }
                }
            } else if (levelLength == 1 && filter.charAt(levelStart) == '#') {
                // '#' must be the last level
                return slash < 0;
            }
            if (slash < 0) {
                return true;
            }
            levelStart = slash + 1;
        }
    }
}
