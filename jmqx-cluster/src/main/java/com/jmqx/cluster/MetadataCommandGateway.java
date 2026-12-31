package com.jmqx.cluster;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * 元数据命令提交网关。
 * 返回值为已提交的日志索引（或全局单调序号），用于后续重放与断点续传。
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public interface MetadataCommandGateway {
    long submit(MetadataCommand command);

    /**
     * 批量提交元数据命令。默认逐条提交；Multi-Raft / 多路复用实现可按分片打包一次提交。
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
     * 异步提交元数据命令。
     */
    default CompletableFuture<Long> submitAsync(MetadataCommand command) {
        return CompletableFuture.completedFuture(submit(command));
    }

    /**
     * 返回承载该命令的共识分片当前已知 leader 地址（host:port）。
     */
    default String leaderEndpoint(MetadataCommand command) {
        return null;
    }

    /**
     * 释放网关持有的网络/线程资源。
     */
    default void close() {
        // default no-op
    }
}
