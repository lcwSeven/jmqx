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

package com.jmqx.router.global;

import java.util.Map;
import java.util.Set;

/**
 * Global subscription registry.
 *
 * Core writes subscription events into log, all nodes apply events into this registry.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public interface GlobalSubscriptionRegistry {

    void apply(GlobalSubscriptionEvent event);

    void clear();

    GlobalSubscriptionMatch match(String topic);

    Map<String, Set<String>> snapshotNodeToTopicKeys();

    long appliedLogIndex();
}
