package com.jmqx.cluster.consensus;

/**
 * Multi-Raft consensus shard domains.
 */
public enum ConsensusShardDomain {
    /**
     * Low-frequency strongly consistent data such as control-plane config, membership leases, blacklists, and built-in users.
     */
    CONTROL,
    /**
     * Subscription routing and Retained metadata, sharded by topicFilter hash.
     */
    ROUTE,
    /**
     * Session online/kick/auth-cache invalidation, sharded by clientId hash.
     */
    SESSION
}
