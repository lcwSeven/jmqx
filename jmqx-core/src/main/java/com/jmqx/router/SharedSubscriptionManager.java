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

import com.jmqx.session.ClientSession;
import com.jmqx.session.SessionRegistry;
import io.netty.channel.Channel;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Shared subscription manager (lock-free read path).
 *
 * <p>Responsibilities:
 * 1. Cap the maximum number of subscribers per shared group
 * 2. Perform lock-free round-robin load balancing over an immutable snapshot array, skipping inactive sessions
 * 3. Detect and evict slow consumers from shared groups</p>
 *
 * @author liucaiwen
 * @date 2026/4/7
 */
public class SharedSubscriptionManager {
    private static final Logger LOG = Logger.getLogger(SharedSubscriptionManager.class.getName());
    private static final String[] EMPTY_MEMBERS = new String[0];

    private volatile int maxSubscribersPerGroup;
    private volatile int slowConsumerStrikeThreshold;
    private final ConcurrentMap<String, SharedGroupState> groupStates = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Set<String>> groupsByClient = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, AtomicInteger> slowConsumerStrikes = new ConcurrentHashMap<>();

    public SharedSubscriptionManager() {
        this(1_000, 3);
    }

    public SharedSubscriptionManager(int maxSubscribersPerGroup, int slowConsumerStrikeThreshold) {
        this.maxSubscribersPerGroup = Math.max(maxSubscribersPerGroup, 1);
        this.slowConsumerStrikeThreshold = Math.max(slowConsumerStrikeThreshold, 1);
    }

    /**
     * Dynamically updates shared subscription limits.
     */
    public void reconfigure(int maxSubscribersPerGroup, int slowConsumerStrikeThreshold) {
        this.maxSubscribersPerGroup = Math.max(maxSubscribersPerGroup, 1);
        this.slowConsumerStrikeThreshold = Math.max(slowConsumerStrikeThreshold, 1);
    }

    /**
     * Registers a member in a shared group.
     *
     * @return true if registered, false if the group is full
     */
    public boolean register(String group, String clientId) {
        if (group == null || group.isBlank() || clientId == null || clientId.isBlank()) {
            return true;
        }

        while (true) {
            SharedGroupState state = groupStates.computeIfAbsent(group, ignored -> new SharedGroupState());
            synchronized (state) {
                if (state.removed) {
                    continue;
                }
                String[] current = state.members;
                for (String member : current) {
                    if (clientId.equals(member)) {
                        return true;
                    }
                }
                if (current.length >= maxSubscribersPerGroup) {
                    LOG.warning("[SHARED] group is full, reject subscribe group=" + group
                        + ", clientId=" + clientId + ", limit=" + maxSubscribersPerGroup);
                    return false;
                }
                String[] next = Arrays.copyOf(current, current.length + 1);
                next[current.length] = clientId;
                state.members = next;
                break;
            }
        }

        groupsByClient.computeIfAbsent(clientId, ignored -> ConcurrentHashMap.newKeySet()).add(group);
        return true;
    }

    public void unregister(String group, String clientId) {
        if (group == null || group.isBlank() || clientId == null || clientId.isBlank()) {
            return;
        }
        SharedGroupState state = groupStates.get(group);
        if (state != null) {
            synchronized (state) {
                String[] current = state.members;
                int index = indexOf(current, clientId);
                if (index >= 0) {
                    if (current.length == 1) {
                        state.members = EMPTY_MEMBERS;
                        state.removed = true;
                        groupStates.remove(group, state);
                    } else {
                        String[] next = new String[current.length - 1];
                        System.arraycopy(current, 0, next, 0, index);
                        System.arraycopy(current, index + 1, next, index, current.length - index - 1);
                        state.members = next;
                    }
                }
            }
        }
        Set<String> groups = groupsByClient.get(clientId);
        if (groups != null) {
            groups.remove(group);
            if (groups.isEmpty()) {
                groupsByClient.remove(clientId, groups);
            }
        }
    }

    public void removeClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return;
        }
        Set<String> groups = groupsByClient.remove(clientId);
        if (groups != null) {
            for (String group : groups) {
                unregister(group, clientId);
            }
        }
        slowConsumerStrikes.remove(clientId);
    }

    /**
     * Selects an available subscriber in a shared group (lock-free, zero-copy snapshot).
     * Skips inactive sessions and evicts slow consumers.
     */
    public String selectSubscriber(String group, Set<String> candidates, SessionRegistry sessionRegistry) {
        if (group == null || group.isBlank() || candidates == null || candidates.isEmpty()) {
            return null;
        }

        SharedGroupState state = groupStates.get(group);
        if (state == null) {
            return null;
        }

        String[] snapshot = state.members;
        int len = snapshot.length;
        if (len == 0) {
            return null;
        }
        int start = Math.floorMod(state.nextIndex.getAndIncrement(), len);

        for (int i = 0; i < len; i++) {
            String clientId = snapshot[(start + i) % len];
            if (!candidates.contains(clientId)) {
                continue;
            }
            ClientSession session = sessionRegistry.get(clientId).orElse(null);
            if (session == null) {
                continue;
            }
            Channel channel = session.channel();
            if (channel == null || !channel.isActive()) {
                continue;
            }
            if (!channel.isWritable()) {
                int strikes = slowConsumerStrikes
                    .computeIfAbsent(clientId, ignored -> new AtomicInteger(0))
                    .incrementAndGet();
                if (strikes >= slowConsumerStrikeThreshold) {
                    unregister(group, clientId);
                    try {
                        channel.close();
                    } catch (Exception ignored) {
                    }
                    LOG.warning("[SHARED] evict slow consumer group=" + group + ", clientId=" + clientId
                        + ", strikes=" + strikes);
                }
                continue;
            }
            slowConsumerStrikes.remove(clientId);
            return clientId;
        }
        return null;
    }

    public List<String> listGroupMembers(String group) {
        SharedGroupState state = groupStates.get(group);
        if (state == null) {
            return Collections.emptyList();
        }
        String[] snapshot = state.members;
        return snapshot.length == 0 ? Collections.emptyList() : List.of(snapshot);
    }

    private static int indexOf(String[] array, String target) {
        for (int i = 0; i < array.length; i++) {
            if (target.equals(array[i])) {
                return i;
            }
        }
        return -1;
    }

    private static final class SharedGroupState {
        private volatile String[] members = EMPTY_MEMBERS;
        private boolean removed;
        private final AtomicInteger nextIndex = new AtomicInteger(0);
    }
}
