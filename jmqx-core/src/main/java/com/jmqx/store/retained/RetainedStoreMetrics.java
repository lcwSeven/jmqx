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

/**
 * Snapshot of retained store runtime metrics.
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public record RetainedStoreMetrics(int entries,
                                   long bytes,
                                   long evictedCount,
                                   long rejectedTooLargeCount,
                                   long rejectedCapacityCount,
                                   long updateCount) {
    public static final RetainedStoreMetrics EMPTY = new RetainedStoreMetrics(0, 0, 0, 0, 0, 0);

}
