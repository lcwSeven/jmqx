package com.jmqx.cluster;

import java.util.Set;

/**
 * Provider for cluster node role and identity.
 * Used to uniformly obtain the node role, node ID, and Core node address list.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public interface ClusterRoleProvider {

    NodeRole role();

    String nodeId();

    Set<String> coreEndpoints();
}
