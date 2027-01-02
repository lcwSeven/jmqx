---
sidebar_position: 1
title: "多节点集群部署"
description: "在物理机或虚拟机上部署生产级 3 Core + N Replicant JMQX 集群，涵盖完整 8 端口防火墙矩阵、ZGC JVM 启动模板、systemd 服务单元、配置覆盖层级与部署后验证步骤。"
---

# 多节点集群部署

## 1. 解决什么问题

单进程运行 MQTT Broker 足以应付开发测试，但生产级物联网平台通常面临两项相互冲突的诉求：

- **共享状态的强一致性**：主题订阅、持久会话、保留消息、规则引擎与集群成员租约必须在节点宕机后保持完整，不能出现脑裂。
- **连接容量的弹性扩展**：数万至数十万的长连接和突发上报流量必须能够水平扩容，而不会拖慢共识层的写入吞吐。

JMQX 通过**控制面与接入面分离**解决这一矛盾：由少量 **Core 节点**（通常 3 或 5 台）组成 Multi-Raft 多数派负责状态协调，由可弹性伸缩的 **Replicant 节点**（`N` 台）承接设备连接并执行节点间直连转发。本文介绍在物理机或虚拟机上部署该拓扑的完整方法，包括防火墙矩阵、JVM 调优、`systemd` 生命周期管理及上线验证。

完整的架构图、角色对比矩阵与复制时序图请参阅 [Core 与 Replicant 集群拓扑模型](../domain-model/cluster-topology.md)。

## 2. 内部机制

### 2.1 配置覆盖层级

启动时，`JmqxConfig.loadDefault()` 按固定顺序从 classpath 加载并展平 YAML 资源，最后用 JVM `-D` 系统属性覆盖：

```mermaid
flowchart LR
  A["模块默认配置<br/>(config/broker.yaml, cluster.yaml, admin.yaml 等)"] --> B["环境覆盖文件<br/>(classpath 下的 jmqx.yaml)"]
  B --> C["JVM 系统属性<br/>(-Djmqx.* 启动参数)"]
  C --> D["最终生效配置"]
```

classpath 的精确加载顺序如下：

1. `config/broker.yaml`
2. `config/security-auth.yaml`
3. `config/security-acl.yaml`
4. `config/retained.yaml`
5. `config/shared.yaml`
6. `config/cluster.yaml`
7. `config/admin.yaml`
8. `config/bridge.yaml`
9. `jmqx.yaml`

任何非空的 `-D` 系统属性（例如 `-Djmqx.cluster.raft.serverId=10.0.0.11:17800`）优先级都高于所有 YAML 层。建议将集群通用参数放在 `jmqx.yaml`，将节点专属标识（`id`、`serverId`、`advertiseEndpoint`）通过启动命令或 `systemd` 环境文件注入，从而在所有节点间复用同一份制品。

### 2.2 完整 8 端口防火墙矩阵

每个 JMQX 节点使用的 8 个 TCP 端口严格划分为公网接入、集群内部 RPC、仅限 Core 的共识通信及运维控制面四个安全域：

| 端口 | 配置项 | 协议 | 默认监听 | 用途 | 安全域 |
| --- | --- | --- | --- | --- | --- |
| `1883` | `jmqx.broker.port` | TCP（MQTT 3.1.1 / 5.0） | `0.0.0.0` | MQTT 明文设备接入 | 公网 / 负载均衡器 |
| `8883` | `jmqx.broker.mqtts.port` | TLS（MQTTS） | `0.0.0.0` | MQTT TLS 加密接入（默认关闭） | 公网 / 负载均衡器 |
| `8083` | `jmqx.broker.websocket.port` | HTTP/WS（`/mqtt`） | `0.0.0.0` | Web/移动端 WebSocket 接入 | 公网 / 负载均衡器 |
| `8084` | `jmqx.broker.wss.port` | HTTPS/WSS（`/mqtt`） | `0.0.0.0` | 加密 WebSocket 接入（默认关闭） | 公网 / 负载均衡器 |
| `7800` | `jmqx.cluster.core.port` | 自定义 Netty RPC | `0.0.0.0` | Core 元数据服务、状态复制与重放推送 | 仅限集群内网 |
| `7900` | `jmqx.cluster.message.port` | 零拷贝 Direct `ByteBuf` TLV | `0.0.0.0` | 跨节点消息直连转发（`stripesPerPeer: 4`） | 仅限集群内网 |
| `17800` | `jmqx.cluster.raft.serverId` | Raft RPC | 可路由 IP / FQDN | Multi-Raft 共识、日志复制与选主 | **仅限 Core 内网** |
| `18081` | `jmqx.admin.panel.port` | HTTP / HTTPS | `127.0.0.1` | 管理控制台（`/admin`）、API v2、`/healthz`、`/readyz`、`/metrics` | 内网 / 监控采集 |

:::warning[严禁暴露内部端口]
绝不要将 `7800`、`7900`、`17800` 暴露给公网或设备子网；只有 `Core` 节点会监听 `17800`。`18081` 默认绑定 `127.0.0.1`，如需跨机访问请限定在隔离的管理网段并按 [TLS 与负载均衡](./tls-and-load-balancing.md) 开启 HTTPS。
:::

### 2.3 跨节点发现与消息流转

假设设备 A 连接到 `Replicant-1` 发布消息，设备 B 连接到 `Replicant-2` 订阅同一主题：

1. 设备 B 在 `Replicant-2` 发起订阅，`Replicant-2` 通过 `7800` 端口将元数据命令转发至 Core Leader。
2. Core 通过 `17800` 端口在 Multi-Raft 多数派（默认 `routeShards: 4`、`sessionShards: 4`）间复制路由变更，再通过 `7800` 推送至集群内所有节点。
3. 设备 A 向 `Replicant-1` 发布消息，`Replicant-1` 直接查询本地无锁路由副本，无需回源 Core。
4. `Replicant-1` 通过 `7900` 端口的条带化连接池（`stripesPerPeer: 4`）将消息**直连转发**给 `Replicant-2`，再由后者投递给设备 B。

动态成员心跳每 `5000 ms` 续约一次租约（`leaseTtlMs: 15000`），自动刷新所有存活节点间的 `nodeEndpoints` 转发映射表。

## 3. 生产启动配置（3 Core + N Replicant）

假设私网规划如下：

- **Core 节点**：`core-1`（`10.0.0.11`）、`core-2`（`10.0.0.12`）、`core-3`（`10.0.0.13`）
- **Replicant 节点**：`replicant-1`（`10.0.0.21`）、`replicant-2`（`10.0.0.22`）……
- **安装目录**：`/opt/jmqx`，可执行包路径 `/opt/jmqx/jmqx-app.jar`，专用系统用户 `jmqx`

### 3.1 准备系统用户、数据目录与共享 `jmqx.yaml`

在每台主机上先执行目录初始化：

```bash
sudo useradd --system --home-dir /opt/jmqx --shell /usr/sbin/nologin jmqx || true
sudo mkdir -p /opt/jmqx/config /var/lib/jmqx/rocksdb /var/lib/jmqx/raft /var/lib/jmqx/admin-rocksdb
sudo chown -R jmqx:jmqx /opt/jmqx /var/lib/jmqx
```

将集群共享配置写入 `/opt/jmqx/config/jmqx.yaml`（并将 `/opt/jmqx/config` 加入 Java classpath，或直接以 `-D` 参数传入）：

```yaml title="/opt/jmqx/config/jmqx.yaml"
jmqx:
  cluster:
    coreEndpoints: 10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800
    membership:
      enabled: true
      heartbeatIntervalMs: 5000
      leaseTtlMs: 15000
    message:
      bindHost: 0.0.0.0
      port: 7900
      stripesPerPeer: 4
    raft:
      groupId: jmqx-metadata
      routeShards: 4
      sessionShards: 4
      initialConf: 10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800
      electionTimeoutMs: 1000
      snapshotIntervalSecs: 1800
  admin:
    panel:
      enabled: true
      host: 0.0.0.0
      port: 18081
      basePath: /admin
```

### 3.2 物理机 / 虚拟机启动模板

JMQX 基于 **Java 25** 运行，默认启用 **ZGC** 与**紧凑对象头**（`-XX:+UseZGC -XX:+UseCompactObjectHeaders`），兼顾低尾延迟与更小的单会话堆内存占用。

```bash title="Core 节点 1（core-1 @ 10.0.0.11）"
java -Xms4g -Xmx4g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=core-1 \
  -Djmqx.cluster.role=core \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.raft.routeShards=4 \
  -Djmqx.cluster.raft.sessionShards=4 \
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \
  -Djmqx.cluster.raft.dataPath=/var/lib/jmqx/raft \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \
  -Djmqx.storage.durability=balanced \
  -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb \
  -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb \
  -Djmqx.admin.auth.password="${JMQX_ADMIN_PASS}" \
  -jar /opt/jmqx/jmqx-app.jar
```

在 `core-2` 与 `core-3` 上，分别将 `jmqx.node.id`、`jmqx.cluster.raft.serverId`、`jmqx.cluster.message.advertiseEndpoint` 改为 `10.0.0.12` 与 `10.0.0.13`。

```bash title="Replicant 节点 1（replicant-1 @ 10.0.0.21）"
java -Xms4g -Xmx4g \
  -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.node.id=replicant-1 \
  -Djmqx.cluster.role=replicant \
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \
  -Djmqx.storage.durability=memory_first \
  -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb \
  -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb \
  -Djmqx.admin.auth.password="${JMQX_ADMIN_PASS}" \
  -jar /opt/jmqx/jmqx-app.jar
```

:::tip[持久性档位选择]
**Core** 节点使用 `balanced`，保证元数据与持久会话具备崩溃恢复能力；**Replicant** 节点使用 `memory_first`，最大化边缘接入层的吞吐性能。WAL 与 fsync 的具体取舍请参阅 [持久化与耐久性策略](../features/persistence-and-durability.md)。
:::

### 3.3 `systemd` 服务单元文件

使用专用 `systemd` 单元将文件描述符上限提升至 `2097152`，并在进程退出前自动触发优雅排水：

```ini title="/etc/systemd/system/jmqx.service"
[Unit]
Description=JMQX Distributed MQTT Broker
Documentation=https://lcwseven.github.io/jmqx/
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=jmqx
Group=jmqx
WorkingDirectory=/opt/jmqx
EnvironmentFile=/etc/jmqx/node.env

LimitNOFILE=2097152
LimitNPROC=65535
TasksMax=infinity

ExecStart=/usr/bin/java ${JMQX_JAVA_OPTS} -jar /opt/jmqx/jmqx-app.jar
ExecStop=/bin/sh -c 'curl -sf -u "admin:${JMQX_ADMIN_PASS}" -X POST http://127.0.0.1:18081/api/v2/node/drain -H "Content-Type: application/json" -d "{\"ratePerSecond\":500}" >/dev/null 2>&1 && sleep 15 || true'
ExecStop=/bin/kill -TERM $MAINPID

TimeoutStopSec=90
Restart=on-failure
RestartSec=5
StandardOutput=journal
StandardError=journal

[Install]
WantedBy=multi-user.target
```

创建权限为 `0600` 的 `/etc/jmqx/node.env`（执行 `sudo chown jmqx:jmqx /etc/jmqx/node.env`），写入节点专属参数：

```bash title="/etc/jmqx/node.env（core-1 示例）"
JMQX_ADMIN_PASS=replace-with-strong-password
JMQX_JAVA_OPTS="-Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.node.id=core-1 -Djmqx.cluster.role=core -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 -Djmqx.cluster.raft.routeShards=4 -Djmqx.cluster.raft.sessionShards=4 -Djmqx.cluster.raft.serverId=10.0.0.11:17800 -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 -Djmqx.cluster.raft.dataPath=/var/lib/jmqx/raft -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 -Djmqx.storage.durability=balanced -Djmqx.storage.rocksdb.path=/var/lib/jmqx/rocksdb -Djmqx.admin.panel.persistence.rocksdb.path=/var/lib/jmqx/admin-rocksdb -Djmqx.admin.auth.password=replace-with-strong-password"
```

重载 `systemd`，先同时拉起 3 台 Core 节点完成初始 Multi-Raft 选主，再启动 Replicant 节点：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now jmqx
sudo systemctl status jmqx
sudo journalctl -u jmqx -n 50 --no-pager
```

### 3.4 上线后集群验证

全部节点启动后依次执行以下三项验证：

```bash title="1. 检查节点健康与就绪状态"
export ADMIN_PASSWORD="replace-with-strong-password"

curl -s http://10.0.0.11:18081/healthz
# {"status":"UP"}

curl -s http://10.0.0.11:18081/readyz
# {"status":"READY"}

curl -s -u "admin:$ADMIN_PASSWORD" http://10.0.0.11:18081/api/v2/status | jq .
```

`GET /api/v2/status` 返回字段示例：

```json
{
  "nodeId": "core-1",
  "nodeRole": "core",
  "nodeIp": "10.0.0.11",
  "javaVersion": "25",
  "activeConnections": 0,
  "activeSessions": 0,
  "activeSubscriptions": 0,
  "retainedCount": 0,
  "activeTraces": 0,
  "inboundBytes": 0,
  "outboundBytes": 0,
  "uptimeMs": 48210,
  "websocketPort": 8083,
  "websocketPath": "/mqtt",
  "draining": false,
  "heapUsedBytes": 214748364,
  "heapMaxBytes": 4294967296,
  "ruleCount": 0
}
```

```bash title="2. 确认全部 Core 与 Replicant 成员租约有效"
curl -s -u "admin:$ADMIN_PASSWORD" http://10.0.0.11:18081/api/v2/cluster/members | jq .
```

检查 `members` 数组中是否包含所有节点，以及每个条目的 `nodeId`、`role`（`CORE` 或 `REPLICANT`）、`messageEndpoint`（`<host>:7900`）、`rpcEndpoint` 和 `draining: false`。

```bash title="3. 跨节点 MQTT 发布/订阅冒烟测试"
# 终端 A：在 replicant-2 (10.0.0.22) 订阅
mosquitto_sub -h 10.0.0.22 -p 1883 -V mqttv5 -t 'cluster/smoke/test' -C 1 -W 10 -v

# 终端 B：向 replicant-1 (10.0.0.21) 发布
mosquitto_pub -h 10.0.0.21 -p 1883 -V mqttv5 -t 'cluster/smoke/test' -m 'hello-cross-node'
```

若终端 A 打印出 `cluster/smoke/test hello-cross-node`，即说明元数据同步（`7800`）、Multi-Raft 共识（`17800`）与节点直连转发（`7900`）均已端到端贯通。

## 4. 关键参数与指标

| 参数 | 默认值 | 生产建议 | 说明 |
| --- | --- | --- | --- |
| `jmqx.node.id` | `node-1` | 唯一主机名 / ID | 集群内严禁重复 |
| `jmqx.cluster.role` | `core` | `core`（3 或 5）/ `replicant`（`N`） | 分离共识与设备接入流量 |
| `jmqx.cluster.raft.routeShards` | `4` | `4`（Core） | 路由写入 Multi-Raft 分片数；`0` 回退单组 |
| `jmqx.cluster.raft.sessionShards` | `4` | `4`（Core） | 会话写入 Multi-Raft 分片数；`0` 回退单组 |
| `jmqx.cluster.raft.snapshotIntervalSecs` | `1800` | `1800` | 快照压缩与日志截断周期（秒）；`0` 关闭 |
| `jmqx.cluster.raft.electionTimeoutMs` | `1000` | `1000` | 跨可用区高延迟链路上需谨慎调大 |
| `jmqx.cluster.message.stripesPerPeer` | `4` | `4` | `7900` 端口每对节点间的并行 TCP 条带数 |
| `jmqx.cluster.dispatch.async.queueCapacity` | `100000` | `100000` | 跨节点异步发布转发队列容量 |
| `jmqx.cluster.membership.heartbeatIntervalMs` | `5000` | `5000` | 动态成员租约心跳间隔 |
| `jmqx.cluster.membership.leaseTtlMs` | `15000` | `15000` | 必须大于 `2 × heartbeatIntervalMs` |
| `jmqx.cluster.replay.maxEvents` | `200000` | `200000` | Core 重放缓冲容量（供落后 Replicant 追赶） |
| `jmqx.storage.durability` | `balanced` | `balanced`（Core）/ `memory_first`（Replicant） | 本地存储 WAL 与 fsync 策略 |

完整参数清单请参阅 [配置参考](../best-practices/configuration-reference.md)，监控看板与 Prometheus 告警规则请参阅 [可观测性与追踪](./observability-and-tracing.md)。

## 5. 限制与常见陷阱

- **`jmqx.cluster.raft.serverId` 严禁填 `0.0.0.0`**：Raft 节点间会直接拨号 `serverId` 与 `initialConf` 中的地址，必须填写其他 Core 可达的真实私网 IP 或 FQDN。
- **确保 `jmqx.node.id` 全局唯一**：节点 ID 冲突会导致成员租约互相覆盖并破坏路由表。
- **多实例共机时必须隔离数据目录**：在同一台测试机启动多个实例时，务必分别指定独立的 `jmqx.cluster.raft.dataPath`、`jmqx.storage.rocksdb.path` 和 `jmqx.admin.panel.persistence.rocksdb.path`，因为 RocksDB 会持有目录级独占 `LOCK` 文件。
- **生产保持 `routeShards=4` 与 `sessionShards=4`**：两者同时设为 `0` 会退化为旧版单 Raft 组，在高并发连接与订阅变动下容易形成单 Leader 写瓶颈。
- **按角色匹配持久性策略**：除非能接受断电丢失最新元数据，否则切勿在生产 Core 节点上启用 `memory_first`。
- **管理员密码首次启动机制**：若保留默认弱口令 `public`，JMQX 会在首次启动时自动生成随机密码并仅在日志中打印一次，之后持久化密码优先生效。在配置 `ExecStop` 自动排水脚本前，请显式指定 `jmqx.admin.auth.password`。
- **跨节点时延要求**：将所有 Core 节点部署在同一低延迟地域内（推荐跨 3 个可用区、往返时延低至个位数毫秒），并通过 [故障演练](./failure-drills.md) 验证多数派容灾能力。

## 相关文档

- [Core 与 Replicant 集群拓扑模型](../domain-model/cluster-topology.md)
- [TLS 与负载均衡](./tls-and-load-balancing.md)
- [Kubernetes 与 Helm 部署](./kubernetes-and-helm.md)
- [管理控制台运维](./admin-console.md)
- [可观测性与追踪](./observability-and-tracing.md)
- [故障演练](./failure-drills.md)
