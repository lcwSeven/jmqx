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

package com.jmqx.router;

import java.util.Collections;
import java.util.Map;
import java.util.Set;

/**
 * Subscription match result separating normal subscribers from shared-group candidates.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class SubscriptionMatchResult {
    private final Set<String> directSubscribers;
    private final Map<String, Set<String>> sharedSubscribersByGroup;

    public SubscriptionMatchResult(Set<String> directSubscribers, Map<String, Set<String>> sharedSubscribersByGroup) {
        this.directSubscribers = directSubscribers == null ? Collections.emptySet() : directSubscribers;
        this.sharedSubscribersByGroup = sharedSubscribersByGroup == null
            ? Collections.emptyMap()
            : sharedSubscribersByGroup;
    }

    public Set<String> getDirectSubscribers() {
        return directSubscribers;
    }

    public Map<String, Set<String>> getSharedSubscribersByGroup() {
        return sharedSubscribersByGroup;
    }
}
