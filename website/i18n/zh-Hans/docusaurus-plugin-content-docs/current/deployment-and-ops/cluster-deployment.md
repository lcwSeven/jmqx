---
sidebar_position: 1
title: "多节点集群部署与 TLS 配置"
description: "先通过集群架构图理解 Core 与 Replicant 各自的角色和跨节点消息流转原理，再按 3 Core + N Replicant 拓扑完成端口规划、节点启动与 TLS 配置。"
---

先通过集群架构图理解 Core 与 Replicant 各自的角色和跨节点消息流转原理，再按 3 Core + N Replicant 拓扑完成端口规划、节点启动与 TLS 配置。

## 集群架构与原理（Core + Replicant） {#dep-architecture}

JMQX 集群采用**控制与接入分离**的设计：把“管状态的集群大脑（Core）”和“接设备的干活节点（Replicant）”拆开，各自独立扩缩容，既保证高可用又避免中心节点成为流量瓶颈。

完整的 Mermaid 架构图、Core/Replicant 职责对比表和跨节点消息流转时序图请参见 [Core 与 Replicant 集群拓扑模型](../domain-model/cluster-topology.md)。

  

## 跨节点消息如何流转？ {#dep-message-flow}

假设**设备 A** 连在 `Replicant-1` 上，向主题 `factory/line1/temp` 发布温度数据；**设备 B** 连在 `Replicant-2` 上订阅了该主题。完整过程只需 4 步：

1. **订阅登记与全集群同步**：设备 B 在 `Replicant-2` 发起订阅 → `Replicant-2` 通过 `7800` 端口告知 `Core` → `Core` 在多数派间完成状态复制（`17800`），并将最新路由更新推送给 `Replicant-1` 等所有节点（`7800`）。
2. **设备发布消息**：设备 A 通过 `1883 / 8883` 把消息发给 `Replicant-1`。
3. **本地查路由（不访问 Core）**：`Replicant-1` 直接查询本地路由副本，立刻发现 `Replicant-2` 上有匹配的订阅者。
4. **跨节点直连投递**：`Replicant-1` 通过 `7900` 端口把消息**直接转发给** `Replicant-2`，再由 `Replicant-2` 推送给设备 B。（如果订阅者就在同一台节点上，直接在内存里投递，无需跨网络。）

:::note[为什么这样设计更容易扩容？]
哪怕你把 Replicant 从 2 台扩容到 20 台，Core 节点之间的协调规模依然只有 3 台，写压力不会随设备消息吞吐暴涨；而且某台 Replicant 宕机或发版重启时，完全不会影响 Core 的高可用状态，负载均衡器摘流后设备重连到健康节点即可继续工作。
:::

## 完整端口矩阵（8 端口） {#dep-ports}

| 端口 | 配置键 | 用途 | 安全域 |
| --- | --- | --- | --- |
| `1883` | `jmqx.broker.port` | MQTT over TCP | 公网 / LB |
| `8883` | `jmqx.broker.mqtts.port` | MQTTS (TLS) | 公网 / LB |
| `8083` | `jmqx.broker.websocket.port` | MQTT over WS（路径 `/mqtt`） | 公网 / LB |
| `8084` | `jmqx.broker.wss.port` | MQTT over WSS (TLS) | 公网 / LB |
| `7800` | `jmqx.cluster.core.port` | 集群状态同步 | 仅集群内网 |
| `7900` | `jmqx.cluster.message.port` | 节点间消息转发 | 仅集群内网 |
| `17800` | `jmqx.cluster.raft.serverId` | 集群共识与自动选主 | 仅 Core 内网 |
| `18081` | `jmqx.admin.panel.port` | 控制台、API v2、探针、`/metrics` | 内网 / 监控 |

## 3 Core + N Replicant 裸机/虚机启动示例 {#dep-cluster}

假设三台 Core IP 为 `10.0.0.11 / 10.0.0.12 / 10.0.0.13`，一台 Replicant IP 为 `10.0.0.21`：

```bash title="Core 节点 1（core-1 @ 10.0.0.11）"
java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=core-1 \
  -Djmqx.cluster.role=core \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.raft.routeShards=4 \
  -Djmqx.cluster.raft.sessionShards=4 \
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \
  -Djmqx.storage.durability=balanced \
  -jar jmqx-app/target/jmqx-app.jar
```

```bash title="Replicant 节点（replicant-1 @ 10.0.0.21）"
java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=replicant-1 \
  -Djmqx.cluster.role=replicant \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \
  -Djmqx.storage.durability=memory_first \
  -jar jmqx-app/target/jmqx-app.jar
```

:::warning[关键注意点]
`jmqx.cluster.raft.serverId` 必须填写其他 Core 节点可路由到的真实 IP 或 FQDN，**绝对不能**使用 `0.0.0.0`。`routeShards` 与 `sessionShards` 同时设为 `0` 时会退化为单一未分片的共识组；生产环境建议保持默认 `4` 个状态分片以分散写入压力。
:::

## 启用 MQTTS (8883) 与 WSS (8884) TLS {#dep-tls}

MQTTS 与 WSS 共用同一组 PEM 证书配置，请确保私钥文件仅对运行 JMQX 的系统用户可读：

```ini title="config/broker.yaml"
jmqx:
  broker:
    mqtts:
      enabled: true
      port: 8883
    wss:
      enabled: true
      port: 8884
      path: /mqtt
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""
```
