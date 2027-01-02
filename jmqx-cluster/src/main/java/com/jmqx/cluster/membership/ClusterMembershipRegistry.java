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

package com.jmqx.cluster.membership;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Dynamic cluster membership registry (maintains nodeId -> lease and endpoint, supporting join/leave listeners for real-time data-plane routing updates).
 */
public final class ClusterMembershipRegistry {
    private final ConcurrentMap<String, ClusterMember> members = new ConcurrentHashMap<>();
    private final List<MembershipListener> listeners = new CopyOnWriteArrayList<>();

    public void addListener(MembershipListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void upsert(ClusterMember member) {
        if (member == null || member.nodeId() == null || member.nodeId().isBlank()) {
            return;
        }
        members.put(member.nodeId(), member);
        for (MembershipListener listener : listeners) {
            listener.onMemberUpsert(member);
        }
    }

    public void remove(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        ClusterMember removed = members.remove(nodeId);
        if (removed != null) {
            for (MembershipListener listener : listeners) {
                listener.onMemberRemoved(nodeId);
            }
        }
    }

    public ClusterMember get(String nodeId) {
        return nodeId == null ? null : members.get(nodeId);
    }

    public String messageEndpoint(String nodeId) {
        ClusterMember member = get(nodeId);
        return member == null ? null : member.messageEndpoint();
    }

    public List<ClusterMember> activeMembers(long nowMs) {
        List<ClusterMember> active = new ArrayList<>();
        for (ClusterMember member : members.values()) {
            if (!member.isExpired(nowMs)) {
                active.add(member);
            }
        }
        return active;
    }

    public List<String> evictExpired(long nowMs) {
        List<String> evicted = new ArrayList<>();
        for (ClusterMember member : members.values()) {
            if (member.isExpired(nowMs) && members.remove(member.nodeId(), member)) {
                evicted.add(member.nodeId());
                for (MembershipListener listener : listeners) {
                    listener.onMemberRemoved(member.nodeId());
                }
            }
        }
        return evicted;
    }

    public interface MembershipListener {
        void onMemberUpsert(ClusterMember member);

        void onMemberRemoved(String nodeId);
    }
}
