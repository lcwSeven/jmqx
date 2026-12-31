package com.jmqx.cluster.consensus;

/**
 * Multi-Raft 共识分片领域。
 */
public enum ConsensusShardDomain {
    /**
     * 控制面配置、成员租约、黑名单、内置用户等低频强一致数据。
     */
    CONTROL,
    /**
     * 订阅路由与 Retained 元数据，按 topicFilter 哈希分片。
     */
    ROUTE,
    /**
     * 会话上线/踢人/认证缓存失效，按 clientId 哈希分片。
     */
    SESSION
}
