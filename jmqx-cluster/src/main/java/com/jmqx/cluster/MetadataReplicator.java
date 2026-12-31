package com.jmqx.cluster;

/**
 * Lifecycle abstraction for metadata replication components.
 * Uniformly manages starting and stopping the replication channel.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public interface MetadataReplicator {
    void start();

    void stop();
}
