package com.jmqx.cluster;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Gateway for submitting metadata commands.
 * Returns the committed log index (or global monotonic sequence) for subsequent replay and resumption.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public interface MetadataCommandGateway {
    long submit(MetadataCommand command);

    /**
     * Submits metadata commands in batch. Defaults to one-by-one submission; Multi-Raft / multiplexed implementations may pack commands per shard into a single commit.
     */
    default long submitBatch(List<MetadataCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return 0L;
        }
        long lastIndex = -1L;
        for (MetadataCommand command : commands) {
            if (command == null) {
                continue;
            }
            long committed = submit(command);
            if (committed < 0L) {
                return -1L;
            }
            lastIndex = Math.max(lastIndex, committed);
        }
        return lastIndex;
    }

    /**
     * Asynchronously submits a metadata command.
     */
    default CompletableFuture<Long> submitAsync(MetadataCommand command) {
        return CompletableFuture.completedFuture(submit(command));
    }

    /**
     * Returns the currently known leader address (host:port) of the consensus shard hosting this command.
     */
    default String leaderEndpoint(MetadataCommand command) {
        return null;
    }

    /**
     * Releases network and thread resources held by this gateway.
     */
    default void close() {
        // default no-op
    }
}
