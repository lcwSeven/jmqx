package com.jmqx.broker.retained;

import com.jmqx.broker.core.AsyncMetadataCommandSubmitter;
import com.jmqx.cluster.MetadataCommand;
import com.jmqx.cluster.MetadataCommandGateway;

import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Logger;

/**
 * Coordinator for submitting and retrying retained-message metadata commands.
 *
 * @author liucaiwen
 * @date 2026/4/12
 */
public class RetainedCommandReplicator {
    private static final String RETAINED_NAMESPACE = "retained.message";
    private static final String OP_RETAINED_UPSERT = "upsert";
    private static final String OP_RETAINED_REMOVE = "remove";

    private final MetadataCommandGateway metadataCommandGateway;
    private final AsyncMetadataCommandSubmitter asyncMetadataCommandSubmitter;
    private final String nodeId;
    private final Logger logger;
    private final ConcurrentMap<String, MetadataCommand> pendingRetainedCommands = new ConcurrentHashMap<>();

    public RetainedCommandReplicator(MetadataCommandGateway metadataCommandGateway, String nodeId, Logger logger) {
        this.metadataCommandGateway = metadataCommandGateway;
        this.asyncMetadataCommandSubmitter = null;
        this.nodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        this.logger = logger == null ? Logger.getLogger(RetainedCommandReplicator.class.getName()) : logger;
    }

    public RetainedCommandReplicator(
        AsyncMetadataCommandSubmitter asyncMetadataCommandSubmitter,
        String nodeId,
        Logger logger
    ) {
        this.metadataCommandGateway = null;
        this.asyncMetadataCommandSubmitter = asyncMetadataCommandSubmitter;
        this.nodeId = (nodeId == null || nodeId.isBlank()) ? "node-1" : nodeId;
        this.logger = logger == null ? Logger.getLogger(RetainedCommandReplicator.class.getName()) : logger;
    }

    public void submitRetainedWithClusterSync(String topic, byte[] payload, int qos) {
        submitRetainedWithClusterSync(topic, payload, qos, 0L);
    }

    public void submitRetainedWithClusterSync(String topic, byte[] payload, int qos, long expireAtMs) {
        MetadataCommand command = buildRetainedCommand(topic, payload, qos, expireAtMs);
        if (command == null) {
            return;
        }
        if (asyncMetadataCommandSubmitter != null) {
            asyncMetadataCommandSubmitter.submitAsync(command, "retained topic=" + topic);
            return;
        }
        if (submitRetainedCommand(command)) {
            pendingRetainedCommands.remove(topic);
            return;
        }
        pendingRetainedCommands.put(topic, command);
    }

    public void retryPendingCommands() {
        if (asyncMetadataCommandSubmitter != null) {
            asyncMetadataCommandSubmitter.triggerDueRetries();
            return;
        }
        if (pendingRetainedCommands.isEmpty()) {
            return;
        }
        pendingRetainedCommands.forEach((topic, command) -> {
            long committed = metadataCommandGateway.submit(command);
            if (committed >= 0) {
                pendingRetainedCommands.remove(topic, command);
            }
        });
    }

    private MetadataCommand buildRetainedCommand(String topic, byte[] payload, int qos, long expireAtMs) {
        if (topic == null || topic.isBlank()) {
            return null;
        }
        byte[] safePayload = payload == null ? new byte[0] : payload;
        String operation = safePayload.length == 0 ? OP_RETAINED_REMOVE : OP_RETAINED_UPSERT;
        // "qos|expireAtMs|base64" (the middle field was absent in earlier versions and parses as 0)
        String value = safePayload.length == 0
                ? null
                : qos + "|" + Math.max(0L, expireAtMs) + "|" + Base64.getEncoder().encodeToString(safePayload);
        return new MetadataCommand(
                RETAINED_NAMESPACE,
                operation,
                topic,
                value,
                nodeId
        );
    }

    private boolean submitRetainedCommand(MetadataCommand command) {
        if (command == null) {
            return false;
        }
        long committedIndex = metadataCommandGateway.submit(command);
        if (committedIndex >= 0) {
            return true;
        }
        logger.warning(() -> "[CLUSTER] retained metadata submit failed, topic=" + command.key()
                + ", operation=" + command.operation());
        return false;
    }
}
