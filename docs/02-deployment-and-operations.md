# JMQX 部署与运维手册

## 1. 环境准备

- JDK 25（项目按 Java 25 编译，依赖紧凑对象头、无 Pinning 虚拟线程等特性）
- Maven 3.9+
- Linux 内核参数按连接规模调优（`ulimit`、`somaxconn`、`tcp_tw_reuse` 等）

## 2. 部署模式

### 2.1 单机快速体验（Docker / Compose / 发行包）

1. **预构建多架构镜像（`linux/amd64` / `linux/arm64`）**：

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
```

> 容器以非特权用户 `jmqx`（uid `1000`）运行。使用命名卷会自动获得正确属主；若绑定宿主机目录，请先执行 `mkdir -p data && sudo chown -R 1000:1000 data`。

2. **Docker Compose（含可选监控与集群栈）**：

```bash
# 单机启动
docker compose up -d --build

# 单机 + Prometheus (:9090) + Grafana (:3000)
docker compose --profile monitoring up -d --build

# 本地 3 Core + 1 Replicant 集群
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

3. **GitHub Release 发行包（需 JDK 25）**：

```bash
curl -LO https://github.com/lcwSeven/jmqx/releases/download/v1.2.0/jmqx-v1.2.0.tar.gz
curl -LO https://github.com/lcwSeven/jmqx/releases/download/v1.2.0/SHA256SUMS.txt
sha256sum -c SHA256SUMS.txt
tar -xzf jmqx-v1.2.0.tar.gz && cd jmqx-v1.2.0
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app.jar
```

4. **开发态启动**：

```bash
./mvnw -pl jmqx-app -am exec:java
```

### 2.2 集群模式（Core + Replicant / Helm Chart）

生产 Kubernetes 推荐使用官方 Helm Chart（OCI 制品已推送至 GHCR）：

```bash
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx --create-namespace \
  --set pdb.enabled=true \
  --set serviceMonitor.enabled=true \
  --set replicant.autoscaling.enabled=true
```

手动部署时推荐拓扑：

- Core：3 台（独立低时延 SSD，挂载持久化卷并设置 `fsGroup: 1000`）
- Replicant：按接入规模弹性扩容（配合 HPA 与 `preStop` 优雅排水）

启动顺序：

1. 启动 Core 并确认选主
2. 启动 Replicant 并等待元数据追平
3. 切流客户端

## 3. 关键配置建议

### 3.1 Core 配置重点

- `jmqx.cluster.raft.serverId`：必须是可达地址
- `jmqx.cluster.raft.initialConf`：首次建群必须一致
- `jmqx.cluster.nodeDownCleanupDelayMs`：建议 10s~60s，根据网络抖动调节
- `jmqx.cluster.replay.maxEvents`：按写入速率预留足够重放缓冲

### 3.2 Replicant 配置重点

- `jmqx.cluster.coreEndpoints`：填全部 Core 元数据地址
- `jmqx.cluster.netty.reconnectBackoffMs`：避免过低导致抖动风暴
- `jmqx.cluster.netty.ackBatchSize` 与 `ackFlushIntervalMs`：平衡实时性与吞吐

## 4. 可观测性与探针

内建健康探针与 Prometheus 指标端点（端口 `18081`）：

- `GET /healthz`：存活探针（返回 `200 {"status":"UP"}`）
- `GET /readyz`：就绪探针（排水期间自动返回 `503 {"status":"DRAINING",...}`）
- `GET /metrics`：Prometheus 指标导出（含 `jmqx_*` 与 `jvm_*`）
- `POST /api/v2/node/drain`：触发限速优雅排水（平滑迁移 MQTT 5.0 连接）

上线至少补齐以下监控：

- 在线连接数、连接建立/断开速率
- PUBLISH 入站速率、投递速率、失败速率
- Core 角色状态（leader/follower）
- 元数据重放滞后（Replicant lastAppliedLogIndex）
- ACK 积压与 in-flight 事件窗口
- 共享订阅慢消费者淘汰次数
- ZGC 最大停顿（`jvm_gc_pause_seconds_max`）与鉴权错误速率（`jmqx_security_auth_error`）

## 5. 常见排障流程

## 5.1 共享订阅收不到消息

1. 检查订阅格式 `$share/{group}/{topicFilter}`
2. 检查发布 topic 与 filter 匹配
3. 检查 ACL/Auth 决策日志
4. 检查客户端 channel 是否 `active` 且 `writable`
5. 检查 Core 元数据提交是否成功
6. 检查 Replicant 是否已追平元数据

## 5.2 Replicant 一直重连 Core

1. 检查 `coreEndpoints` 可达性
2. 检查 Core 端口监听和防火墙
3. 检查请求超时是否过低
4. 检查 Core 是否频繁 leader 切换

## 5.3 JDK 反射封装报错（InaccessibleObjectException）

报错示例：

`Unable to make field transient java.lang.Object[] java.util.ArrayList.elementData accessible`

解决：

- Maven 启动使用 `.mvn/jvm.config`（已内置）
- Fat JAR 或 IDE 启动需同时添加以下 VM 参数：
  - `--add-opens=java.base/java.util=ALL-UNNAMED`
  - `--add-opens=java.base/java.lang=ALL-UNNAMED`

## 6. 升级与变更建议

1. 先灰度 Replicant，再滚动 Core；每次下线前通过 `POST /api/v2/node/drain` 平滑排水（Kubernetes `preStop` 已自动触发）
2. 保持 `initialConf` 与现网成员管理策略一致
3. 默认 `jmqx.cluster.raft.snapshotIntervalSecs=1800`（每 30 分钟自动执行压缩状态机快照与 Raft 日志截断；`0` 表示关闭）；升级前请在节点停止或排水完成后备份本地数据目录（`jmqx.storage.rocksdb.path` 及 `jmqx.cluster.raft.dataPath`）
4. 升级后优先验证：
   - `/healthz`、`/readyz` 与 `/metrics`
   - 元数据写入链路
   - 共享订阅投递链路
   - 节点下线清理链路

