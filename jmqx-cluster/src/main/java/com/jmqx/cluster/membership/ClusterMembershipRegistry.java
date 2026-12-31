package com.jmqx.cluster.membership;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 动态集群成员注册表（维护 nodeId -> 租约与端点，支持监听动态上下线以实时更新数据面路由）。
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
