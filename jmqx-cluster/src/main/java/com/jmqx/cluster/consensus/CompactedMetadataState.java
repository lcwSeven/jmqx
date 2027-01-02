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

package com.jmqx.cluster.consensus;

import com.jmqx.cluster.ClusterMetadataCommandApplier;
import com.jmqx.cluster.MetadataCommand;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic, thread-safe compacted state machine backing SOFAJRaft snapshots.
 * Tracks only live metadata state per shard (compacting repeated heartbeats, overwrites, and deletes)
 * so snapshots stay bounded and restarts / lagging followers recover without replaying full log history.
 * Never consults wall-clock time so all replicas converge to identical state.
 */
public final class CompactedMetadataState {
    /** Default deterministic LRU bound for replicated {@code session.client} online markers. */
    public static final int DEFAULT_MAX_SESSION_ONLINE_ENTRIES = 100_000;

    private final int maxSessionOnlineEntries;
    private final Map<String, MetadataCommand> routes = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> retained = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> adminSecurityConfigs = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> adminClusterConfigs = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> adminBridgeConfigs = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> builtInUsers = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> blacklistEntries = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> membership = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> rules = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> sessionOnline = new LinkedHashMap<>();
    private final Map<String, MetadataCommand> otherEntries = new LinkedHashMap<>();
    private long appliedCommandCount;

    public CompactedMetadataState() {
        this(DEFAULT_MAX_SESSION_ONLINE_ENTRIES);
    }

    public CompactedMetadataState(int maxSessionOnlineEntries) {
        this.maxSessionOnlineEntries = Math.max(1, maxSessionOnlineEntries);
    }

    /** Immutable snapshot payload captured synchronously on the Raft FSM thread. */
    public record SnapshotData(long appliedCommandCount, List<MetadataCommand> commands) {
        public SnapshotData {
            commands = commands == null ? List.of() : List.copyOf(commands);
        }
    }

    public synchronized void apply(MetadataCommand command) {
        if (command == null || command.namespace() == null) {
            return;
        }
        appliedCommandCount++;
        applyInternal(command);
    }

    public synchronized SnapshotData captureSnapshot() {
        List<MetadataCommand> commands = new ArrayList<>(size());
        commands.addAll(routes.values());
        commands.addAll(retained.values());
        commands.addAll(adminSecurityConfigs.values());
        commands.addAll(adminClusterConfigs.values());
        commands.addAll(adminBridgeConfigs.values());
        commands.addAll(builtInUsers.values());
        commands.addAll(blacklistEntries.values());
        commands.addAll(membership.values());
        commands.addAll(rules.values());
        commands.addAll(sessionOnline.values());
        commands.addAll(otherEntries.values());
        return new SnapshotData(appliedCommandCount, commands);
    }

    public synchronized int size() {
        return routes.size()
            + retained.size()
            + adminSecurityConfigs.size()
            + adminClusterConfigs.size()
            + adminBridgeConfigs.size()
            + builtInUsers.size()
            + blacklistEntries.size()
            + membership.size()
            + rules.size()
            + sessionOnline.size()
            + otherEntries.size();
    }

    public synchronized long appliedCommandCount() {
        return appliedCommandCount;
    }

    /**
     * Replaces this shard's compacted state with {@code incoming} and returns the ordered list of
     * commands to replay against downstream projections: compensating deletions for stale entries
     * that disappeared relative to the previous state, followed by every live entry in {@code incoming}.
     */
    public synchronized List<MetadataCommand> replaceFromSnapshot(SnapshotData incoming) {
        CompactedMetadataState next = new CompactedMetadataState(maxSessionOnlineEntries);
        List<MetadataCommand> incomingCommands = incoming == null ? List.of() : incoming.commands();
        for (MetadataCommand command : incomingCommands) {
            if (command != null && command.namespace() != null) {
                next.applyInternal(command);
            }
        }
        long nextCount = incoming == null ? 0L : Math.max(0L, incoming.appliedCommandCount());

        List<MetadataCommand> replay = new ArrayList<>(incomingCommands.size() + 16);
        appendCompensatingDeletes(this.routes, next.routes, ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE, "unregister", false, replay);
        appendCompensatingDeletes(this.retained, next.retained, ClusterMetadataCommandApplier.RETAINED_NAMESPACE, "remove", false, replay);
        appendCompensatingDeletes(this.membership, next.membership, ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE, "remove", false, replay);
        appendCompensatingDeletes(this.rules, next.rules, ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE, "delete", false, replay);
        appendCompensatingDeletes(this.builtInUsers, next.builtInUsers, ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE, "delete", false, replay);
        appendCompensatingDeletes(this.blacklistEntries, next.blacklistEntries, ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE, "delete", true, replay);

        replaceMap(this.routes, next.routes);
        replaceMap(this.retained, next.retained);
        replaceMap(this.adminSecurityConfigs, next.adminSecurityConfigs);
        replaceMap(this.adminClusterConfigs, next.adminClusterConfigs);
        replaceMap(this.adminBridgeConfigs, next.adminBridgeConfigs);
        replaceMap(this.builtInUsers, next.builtInUsers);
        replaceMap(this.blacklistEntries, next.blacklistEntries);
        replaceMap(this.membership, next.membership);
        replaceMap(this.rules, next.rules);
        replaceMap(this.sessionOnline, next.sessionOnline);
        replaceMap(this.otherEntries, next.otherEntries);
        this.appliedCommandCount = nextCount;

        replay.addAll(next.captureSnapshot().commands());
        return replay;
    }

    private void applyInternal(MetadataCommand command) {
        String ns = command.namespace();
        String op = command.operation() == null ? "" : command.operation();
        String key = nullToEmpty(command.key());

        if (ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE.equals(ns)) {
            String routeKey = compoundKey(nullToEmpty(command.sourceNodeId()), nullToEmpty(command.value()), key);
            if ("unregister".equals(op)) {
                routes.remove(routeKey);
            } else if ("register".equals(op)) {
                routes.put(routeKey, command);
            }
            return;
        }
        if (ClusterMetadataCommandApplier.RETAINED_NAMESPACE.equals(ns)) {
            if ("remove".equals(op)) {
                retained.remove(key);
            } else if ("upsert".equals(op)) {
                retained.put(key, command);
            }
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_SECURITY_NAMESPACE.equals(ns)) {
            applyUpsertOrDelete(adminSecurityConfigs, key, op, command);
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_CLUSTER_NAMESPACE.equals(ns)) {
            applyUpsertOrDelete(adminClusterConfigs, key, op, command);
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_BRIDGE_NAMESPACE.equals(ns)) {
            applyUpsertOrDelete(adminBridgeConfigs, key, op, command);
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_BUILT_IN_USER_NAMESPACE.equals(ns)) {
            if ("clear".equals(op)) {
                builtInUsers.clear();
            } else {
                applyUpsertOrDelete(builtInUsers, key, op, command);
            }
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_BLACKLIST_NAMESPACE.equals(ns)) {
            String blKey = blacklistKey(key, command.value());
            applyUpsertOrDelete(blacklistEntries, blKey, op, command);
            return;
        }
        if (ClusterMetadataCommandApplier.MEMBERSHIP_NAMESPACE.equals(ns)) {
            if ("remove".equals(op)) {
                membership.remove(key);
            } else if ("upsert".equals(op)) {
                membership.put(key, command);
            }
            return;
        }
        if (ClusterMetadataCommandApplier.ADMIN_RULES_NAMESPACE.equals(ns)) {
            applyUpsertOrDelete(rules, key, op, command);
            return;
        }
        if (ClusterMetadataCommandApplier.SESSION_NAMESPACE.equals(ns)) {
            if ("online".equals(op)) {
                // Remove and re-put to keep deterministic insertion/recency order matching Raft log order.
                sessionOnline.remove(key);
                sessionOnline.put(key, command);
                while (sessionOnline.size() > maxSessionOnlineEntries) {
                    var iterator = sessionOnline.entrySet().iterator();
                    if (!iterator.hasNext()) {
                        break;
                    }
                    iterator.next();
                    iterator.remove();
                }
            }
            // "kick" and "auth_cache_evict" are ephemeral one-shot signals and are not persisted in snapshots.
            return;
        }
        String otherKey = compoundKey(ns, key);
        if ("delete".equals(op) || "remove".equals(op) || "unregister".equals(op)) {
            otherEntries.remove(otherKey);
        } else {
            otherEntries.put(otherKey, command);
        }
    }

    private static void applyUpsertOrDelete(
        Map<String, MetadataCommand> target,
        String key,
        String operation,
        MetadataCommand command
    ) {
        if ("delete".equals(operation) || "remove".equals(operation)) {
            target.remove(key);
        } else if ("upsert".equals(operation)) {
            target.put(key, command);
        }
    }

    private static void appendCompensatingDeletes(
        Map<String, MetadataCommand> previous,
        Map<String, MetadataCommand> incoming,
        String namespace,
        String deleteOperation,
        boolean preserveValue,
        List<MetadataCommand> out
    ) {
        for (Map.Entry<String, MetadataCommand> entry : previous.entrySet()) {
            if (incoming.containsKey(entry.getKey())) {
                continue;
            }
            MetadataCommand old = entry.getValue();
            if (old == null) {
                continue;
            }
            String value;
            if (ClusterMetadataCommandApplier.SUBSCRIPTION_NAMESPACE.equals(namespace) || preserveValue) {
                value = old.value();
            } else {
                value = "";
            }
            out.add(new MetadataCommand(namespace, deleteOperation, old.key(), value, old.sourceNodeId()));
        }
    }

    private static void replaceMap(Map<String, MetadataCommand> target, Map<String, MetadataCommand> source) {
        target.clear();
        target.putAll(source);
    }

    private static String blacklistKey(String clusterId, String rawValue) {
        if (rawValue != null && !rawValue.isBlank()) {
            try {
                byte[] decoded = Base64.getDecoder().decode(rawValue);
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(decoded));
                if (in.available() >= 9 && in.readByte() == 1) {
                    String type = readLengthPrefixedUtf8(in);
                    String entryValue = readLengthPrefixedUtf8(in);
                    return compoundKey(clusterId, type, entryValue);
                }
            } catch (Exception ignored) {
                // Fall back to raw key for synthetic/non-Base64 values.
            }
        }
        return compoundKey(clusterId, "", nullToEmpty(rawValue));
    }

    private static String readLengthPrefixedUtf8(DataInputStream in) throws Exception {
        int len = in.readInt();
        if (len <= 0) {
            return "";
        }
        if (len > in.available()) {
            throw new IllegalArgumentException("truncated blacklist entry");
        }
        return new String(in.readNBytes(len), StandardCharsets.UTF_8);
    }

    private static String compoundKey(String... parts) {
        StringBuilder sb = new StringBuilder(64);
        for (String part : parts) {
            String safe = nullToEmpty(part);
            sb.append(safe.length()).append(':').append(safe).append('|');
        }
        return sb.toString();
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
