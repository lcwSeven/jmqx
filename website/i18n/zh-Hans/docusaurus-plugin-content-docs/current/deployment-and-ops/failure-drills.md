---
sidebar_position: 4
title: "集群故障演练与排障手册"
description: "提供 4 套可直接执行的生产级故障演练 SOP，以及 SRE 与平台运维高频问题排查清单。"
---

提供 4 套可直接执行的生产级故障演练 SOP，以及 SRE 与平台运维高频问题排查清单。

## 4 套标准故障演练 SOP {#drill-sops}

### 演练 1：Core Leader 进程强制终止（验证自动选主）

1. 准备 3 Core + 2 Replicant 集群，记录当前各节点的 `GET /api/v2/cluster/members` 输出。
2. 强制停止当前担任 Leader 的 Core 节点，观察日志中其余 2 个节点在 `electionTimeoutMs`（默认 `1000ms`）内完成新 Leader 选举。
3. 在 Replicant 上持续发起订阅与 `POST /api/v2/rules`，确认写入仍可正常提交。

### 演练 2：单 Core 离线重启追平

重新拉起被停止的 Core 节点，确认该节点自动从集群追平最新状态与快照，且原有规则、保留消息与持久化会话均保持一致。

### 演练 3：Replicant 短时断链与自动恢复

隔离某台 Replicant 与 Core 的 `7800` 端口 5 秒（小于默认 `nodeDownCleanupDelayMs=15000`），恢复网络后观察该节点自动重连并从断点位置无损追平，全局路由无需重建。

### 演练 4：优雅排水无损迁移

压测保持 5k MQTT 5.0 连接在线，调用 `POST /api/v2/node/drain`，验证 `/readyz` 切换为 `503`，存量客户端平稳迁往其他健康节点且无大量连接错误。

## 高频排障 FAQ {#drill-faq}

| 现象 | 原因与处理方案 |
| --- | --- |
| 启动报 `Unable to make field ... ArrayList.elementData accessible` | JVM 缺少反射开放参数，补齐 `--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED`。 |
| 持久化存储抛 `LOCK: No locks available` | 同一本地数据目录被多个 JMQX 进程同时打开。请为每个节点配置独立的数据目录或独立的 Kubernetes PVC（参见部署清单中的存储路径配置）。 |
| 共享订阅消费者收不到消息 | 依次检查：① 格式是否为 `$share/{group}/{filter}`；② topic 是否匹配；③ ACL 是否放行 `SUBSCRIBE` 与 `PUBLISH`；④ 消费者连接是否正常可写；⑤ 集群状态分片是否已选出 Leader。 |
| 如何确认 Linux 已启用 `io_uring` / `epoll` | 查看启动日志中的网络传输模式探测输出；或显式传入 `-Djmqx.transport.type=io_uring` / `epoll`。 |
| 规则更新返回 HTTP `400` | 规则 SQL 校验未通过（如缺少 `FROM "topicFilter"` 或主题未加引号），按响应体 `message` 修正即可，不会影响运行中的规则。 |
