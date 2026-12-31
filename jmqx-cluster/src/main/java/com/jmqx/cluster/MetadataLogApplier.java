package com.jmqx.cluster;

/**
 * Metadata log applier.
 * Applies committed commands in log order to local read models (such as the global routing table).
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public interface MetadataLogApplier {
    void apply(long logIndex, MetadataCommand command);
}
