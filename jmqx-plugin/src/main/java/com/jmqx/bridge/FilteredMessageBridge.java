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

package com.jmqx.bridge;

import java.util.ArrayList;
import java.util.List;

/**
 * Forwards messages to the downstream bridge only when the topic matches the filter.
 *
 * @author liucaiwen
 * @date 2026/4/15
 */
public class FilteredMessageBridge implements MessageBridge {
    private final MessageBridge delegate;
    private final List<String> filters;

    public FilteredMessageBridge(MessageBridge delegate, List<String> filters) {
        this.delegate = delegate;
        this.filters = new ArrayList<>(filters);
    }

    @Override
    public void publish(BridgeMessage message) {
        String topic = message == null ? null : message.topic();
        if (topic == null || topic.isBlank()) {
            return;
        }
        for (String filter : filters) {
            if (matchesTopicFilter(filter, topic)) {
                delegate.publish(message);
                return;
            }
        }
    }

    @Override
    public void close() {
        delegate.close();
    }

    private static boolean matchesTopicFilter(String filter, String topic) {
        if (filter == null || filter.isBlank() || topic == null || topic.isBlank()) {
            return false;
        }
        String[] filterLevels = filter.split("/", -1);
        String[] topicLevels = topic.split("/", -1);
        int filterIndex = 0;
        int topicIndex = 0;

        while (filterIndex < filterLevels.length && topicIndex < topicLevels.length) {
            String currentFilterLevel = filterLevels[filterIndex];
            String currentTopicLevel = topicLevels[topicIndex];

            if ("#".equals(currentFilterLevel)) {
                return filterIndex == filterLevels.length - 1;
            }
            if ("+".equals(currentFilterLevel)) {
                filterIndex++;
                topicIndex++;
                continue;
            }
            if (!currentFilterLevel.equals(currentTopicLevel)) {
                return false;
            }
            filterIndex++;
            topicIndex++;
        }

        if (filterIndex == filterLevels.length && topicIndex == topicLevels.length) {
            return true;
        }
        return filterIndex == filterLevels.length - 1 && "#".equals(filterLevels[filterIndex]);
    }
}
