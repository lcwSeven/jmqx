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

package com.jmqx.store.rocksdb;

import com.jmqx.store.retained.RetainedMessage;
import com.jmqx.store.retained.RetainedOverflowStrategy;
import com.jmqx.store.retained.RetainedStoreProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The persisted caps ({@code maxPersistedEntries} / {@code maxPersistedBytes}) bound what stays on disk. */
class RocksDbRetainedMessageStoreTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldRejectNewTopicsOnceThePersistedEntryCapIsReached() {
        RetainedStoreProperties properties = properties(RetainedOverflowStrategy.REJECT_NEW);
        properties.setMaxPersistedEntries(2);
        withStore(properties, store -> {
            store.saveOrRemove(retained("factory/a", 1));
            store.saveOrRemove(retained("factory/b", 2));
            store.saveOrRemove(retained("factory/c", 3));

            assertEquals(2, store.metrics().entries());
            assertEquals(1, store.metrics().rejectedCapacityCount());
            assertTrue(store.findByTopicFilter("factory/c").isEmpty());

            // Updating a topic that is already persisted does not count as a new entry.
            store.saveOrRemove(retained("factory/a", 7));
            assertArrayEquals("p7".getBytes(StandardCharsets.UTF_8),
                store.findByTopicFilter("factory/a").get(0).payload());
            assertEquals(1, store.metrics().rejectedCapacityCount());

            // Freeing a slot lets the refused topic in.
            store.saveOrRemove(new RetainedMessage("factory/b", new byte[0], 0, true, 0L));
            store.saveOrRemove(retained("factory/c", 3));
            assertEquals(2, store.metrics().entries());
            assertEquals(List.of("factory/a", "factory/c"), topics(store));
        });
    }

    @Test
    void shouldRejectNewTopicsOnceThePersistedByteCapIsReached() {
        RetainedStoreProperties properties = properties(RetainedOverflowStrategy.REJECT_NEW);
        properties.setMaxPersistedEntries(0);
        properties.setMaxPersistedBytes(1L);
        withStore(properties, store -> {
            store.saveOrRemove(retained("factory/a", 1));
            assertEquals(0, store.metrics().entries());
            assertEquals(1, store.metrics().rejectedCapacityCount());
            assertTrue(topics(store).isEmpty());
        });
    }

    @Test
    void shouldEvictTheLeastRecentlyUsedRetainedMessageFromDiskWhenOverThePersistedCap() {
        RetainedStoreProperties properties = properties(RetainedOverflowStrategy.EVICT_LRU);
        properties.setMaxPersistedEntries(2);
        // Keep the hot cache large enough to hold everything: the eviction below must be driven by the
        // persisted cap, not by the cache cap.
        properties.setMaxEntries(100);
        properties.setMaxBytes(1024 * 1024);
        withStore(properties, store -> {
            store.saveOrRemove(retained("factory/a", 1));
            store.saveOrRemove(retained("factory/b", 2));
            assertEquals(1, store.findByTopicFilter("factory/a").get(0).qos());
            store.saveOrRemove(retained("factory/c", 3));

            assertEquals(2, store.metrics().entries());
            assertEquals(1, store.metrics().evictedCount());
            assertEquals(0, store.metrics().rejectedCapacityCount());
            assertEquals(List.of("factory/a", "factory/c"), topics(store));
        });

        // The eviction is durable: b is gone after reopening the same directory.
        withStore(properties, reopened -> {
            assertEquals(List.of("factory/a", "factory/c"), topics(reopened));
            assertEquals(2, reopened.metrics().entries());
        });
    }

    @Test
    void shouldEvictByKeyOrderOnDiskWhenTheHotCacheHoldsNoCandidate() {
        RetainedStoreProperties properties = properties(RetainedOverflowStrategy.EVICT_LRU);
        properties.setMaxPersistedEntries(2);
        properties.setMaxEntries(100);
        properties.setMaxBytes(1024 * 1024);
        withStore(properties, store -> {
            store.saveOrRemove(retained("factory/b", 2));
            store.saveOrRemove(retained("factory/a", 1));
        });
        // A fresh instance starts with an empty cache, so the victim can only come from the disk order.
        withStore(properties, reopened -> {
            reopened.saveOrRemove(retained("factory/c", 3));

            assertEquals(2, reopened.metrics().entries());
            assertEquals(1, reopened.metrics().evictedCount());
            assertEquals(0, reopened.metrics().rejectedCapacityCount());
            assertEquals(List.of("factory/b", "factory/c"), topics(reopened));
        });
    }

    @Test
    void shouldReplaceATopicWithoutEvictingItselfWhenItIsTheOnlyEntry() {
        RetainedStoreProperties properties = properties(RetainedOverflowStrategy.EVICT_LRU);
        properties.setMaxPersistedEntries(1);
        properties.setMaxEntries(100);
        properties.setMaxBytes(1024 * 1024);
        withStore(properties, store -> {
            store.saveOrRemove(retained("factory/a", 1));
            store.saveOrRemove(retained("factory/a", 9));

            assertEquals(1, store.metrics().entries());
            assertEquals(0, store.metrics().evictedCount());
            assertEquals(0, store.metrics().rejectedCapacityCount());
            assertArrayEquals("p9".getBytes(StandardCharsets.UTF_8),
                store.findByTopicFilter("factory/a").get(0).payload());
        });
    }

    private static void withStore(RetainedStoreProperties properties, Consumer<RocksDbRetainedMessageStore> body) {
        RocksDbRetainedMessageStore store = new RocksDbRetainedMessageStore(properties);
        try {
            body.accept(store);
        } finally {
            store.close();
        }
    }

    private RetainedStoreProperties properties(RetainedOverflowStrategy strategy) {
        RetainedStoreProperties properties = new RetainedStoreProperties();
        properties.setRocksdbPath(tempDir.resolve("retained-rocksdb").toString());
        properties.setOverflowStrategy(strategy);
        return properties;
    }

    private static RetainedMessage retained(String topic, int marker) {
        return new RetainedMessage(
            topic,
            ("p" + marker).getBytes(StandardCharsets.UTF_8),
            marker % 2,
            true,
            0L
        );
    }

    private static List<String> topics(RocksDbRetainedMessageStore store) {
        return store.findByTopicFilter("#").stream().map(RetainedMessage::topic).sorted().toList();
    }
}
