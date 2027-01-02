---
sidebar_position: 2
title: "MQTT 3.1.1 与 5.0 协议支持"
description: "完整的 MQTT 3.1.1 与 5.0 能力矩阵、会话与遗嘱生命周期、可运行客户端示例、原因码速查、CI 互操作矩阵以及已知能力边界。"
---

JMQX 完整兼容 MQTT 3.1.1 并支持核心 MQTT 5.0 特性——涵盖 QoS 0/1/2 可靠投递、会话恢复、流量控制、主题别名、订阅选项、属性透传以及清晰的协议原因码，让存量嵌入式设备与现代 MQTT 5.0 后端服务能够稳定互通。

## 1. 解决什么问题与协议能力矩阵 {#mqtt-matrix}

实际物联网项目通常无法一次性升级所有终端固件。JMQX 在同一套监听器上同时承载 MQTT 3.1.1 与 MQTT 5.0 发布/订阅，并提供确定的流控行为与明确的原因码，而不是静默断开连接。

| 特性 | MQTT 3.1.1 | MQTT 5.0 | 行为说明与适用场景 |
| --- | --- | --- | --- |
| **QoS 0 / 1 / 2** | ✓ | ✓ | 最多一次（`0`）用于高频遥测，至少一次（`1`）用于指令/状态，恰好一次（`2`）用于关键事务。全局上限由 `jmqx.broker.maxQos` 控制（默认 `2`）。 |
| **Clean Start 与会话过期** | `cleanSession` | ✓ | 控制断连后是否保留订阅与离线队列。MQTT 5.0 支持 `0`（立即清理）、有限秒数或 `0xFFFFFFFF`（永不过期）。MQTT 3.1.1 的 `cleanSession=0` 会话默认在 `jmqx.broker.session.persistentExpirySeconds`（`604800` 秒 / 7 天；`0` 为永不过期）后清理。 |
| **服务端分配 ClientId** | ✓（空 ID 且 `cleanSession=true`） | ✓ | MQTT 3.1.1 下当 `clientId` 为空且 `cleanSession=true` 时自动分配 `jmqx-<uuid>`（§3.1.3.1），`cleanSession=false` 时拒绝并返回 `IDENTIFIER_REJECTED`；MQTT 5.0 通过 `CONNACK` 的 `Assigned Client Identifier` 属性下发。 |
| **动态 KeepAlive** | ✓ | ✓ | 按协商 KeepAlive 的 `1.5×`（向上取整）检测空闲连接，在省电与及时触发遗嘱之间取得平衡。 |
| **主题别名（Topic Alias）** | — | ✓ | 将重复的长主题名映射为短整数别名（默认每连接 `64` 个，通过 `TOPIC_ALIAS_MAXIMUM` 通告），节省蜂窝/LPWAN 带宽。 |
| **接收最大值（Receive Maximum）** | — | ✓ | 按客户端声明窗口控制出站 QoS 1/2 并发（含会话恢复），超出部分排队等待确认释放。**互操作说明**：默认 `65535` 会按 §3.2.2.3.3 从 `CONNACK` 中省略，规避 Eclipse Paho v5 `1.2.5` 有符号短整型 bug（`0xFFFF → -1`，`MqttException(32202)`）。 |
| **最大报文长度（Maximum Packet Size）** | — | ✓ | 自动跳过超出客户端声明上限的出站报文（`estimatedTopicBytes + payloadBytes + 4 > maxPacketSize`），保护内存受限设备。 |
| **遗嘱延迟间隔（Will Delay Interval）** | — | ✓ | 异常断连后按 `min(Will Delay, Session Expiry)` 延迟发布遗嘱；若窗口内重连则立即取消。 |
| **消息过期间隔（Message Expiry Interval）** | — | ✓ | 为离线队列、QoS 2 与保留消息（含跨节点复制）附带 TTL，避免设备重连后执行过期指令。 |
| **订阅选项（`NL` / `RAP` / `RH` / `SubId`）** | — | ✓ | `No Local` 阻止自发自收，`Retain As Published` 保留原始 `RETAIN` 标志，`Retain Handling`（`0`/`1`/`2`）控制订阅时的保留消息重放，`Subscription Identifier` 标记匹配投递。 |
| **属性透传** | — | ✓ | 在本地、跨节点、QoS 2 与离线队列路径上端到端透传 `User Properties`、`Payload Format Indicator`、`Content Type`、`Response Topic` 与 `Correlation Data`。 |
| **`DISCONNECT` 原因码** | 断开时不发遗嘱 | ✓ | 支持 `0x00`（正常断开并丢弃遗嘱）、`0x04`（断开并触发遗嘱）、`0x82`（协议错误，如空发布主题或重复 `CONNECT`）、`0x8B`（节点摘流关闭）与 `0x8E`（会话被接管）。 |
| **`UNSUBACK` 分主题原因码** | 空载荷 | ✓ | 为每个退订主题过滤器返回独立原因码（成功为 `0x00`）。 |
| **`PUBCOMP 0x92`** | 标准 `PUBCOMP` | ✓ | 当 `PUBREL` 携带未知报文 ID 时返回 `0x92`（`Packet Identifier not found`）。 |

## 2. 内部机制与会话/遗嘱生命周期 {#mqtt-lifecycle}

当客户端重连、接管同名 `clientId` 或异常掉线时，JMQX 会串行化处理会话状态切换，防止旧连接的延迟断连事件误删新会话，并保证遗嘱消息最多触发一次：

```mermaid
sequenceDiagram
  participant C1 as "客户端 A（旧连接）"
  participant C2 as "客户端 A（新连接）"
  participant B as "JMQX Broker"
  C1->>B: "CONNECT (MQTT 5.0, clientId=gw-01, Will Delay=30s)"
  B-->>C1: "CONNACK (TopicAliasMax=64, 省略默认 ReceiveMax=65535)"
  Note over C1,B: "遗嘱写入 RocksDB (cf_will)"
  C2->>B: "CONNECT (同名 clientId=gw-01)"
  B-->>C1: "DISCONNECT (0x8E Session Taken Over)"
  B-->>C2: "CONNACK (sessionPresent=true/false)"
  Note over B: "C1 清理与 C2 创建串行化；新会话与遗嘱完好保留"
  C2->>B: "DISCONNECT (0x00 Normal)"
  Note over B: "正常断开，遗嘱被清理"
```

- **正常断开**（3.1.1 的 `DISCONNECT` 或 5.0 的 `DISCONNECT 0x00`）：直接丢弃待发遗嘱，不对外发布。
- **异常断连或 `DISCONNECT 0x04`**：在 `min(Will Delay, Session Expiry)` 后发布遗嘱；若窗口内重连则取消。
- **同名 `clientId` 接管**：先向旧 MQTT 5.0 连接发送 `DISCONNECT 0x8E` 再关闭旧 socket。清理逻辑对单连接幂等，且仅当旧连接仍是当前会话持有者时才执行状态删除。
- **慢消费者背压**：当订阅端 socket 写缓冲超过高水位线时，QoS 0 消息会直接丢弃并计入 `jmqx_broker_publish_dropped_not_writable`，QoS 1/2 消息则留在会话队列等待可写后继续投递。

## 3. 可运行配置与客户端示例 {#mqtt-examples}

### Broker 协议调优（`config/broker.yaml`）

```yaml title="config/broker.yaml"
jmqx:
  broker:
    maxQos: 2
    readerIdleSeconds: 120
    maxSubscriptionsPerClient: 1000
    maxWillPayloadBytes: 1048576
    publish:
      # 标准 MQTT 行为：除非订阅开启 NL=1，否则客户端会收到自己发布的消息。
      noLocalEnabled: false
    session:
      # MQTT 3.1.1 cleanSession=0 会话过期时间（默认 7 天）；0 表示永不过期。
      persistentExpirySeconds: 604800
```

### 注册延迟遗嘱（MQTT 5.0）

```bash title="mosquitto_sub — 持久会话 + 延迟遗嘱"
mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \
  -D connect session-expiry-interval 300 \
  --will-topic 'devices/gw-01/status' \
  --will-payload '{"online":false}' \
  --will-qos 1 --will-retain \
  -D will will-delay-interval 30 \
  -t 'devices/gw-01/cmd'
```

### 使用属性、`No Local` 与 `$share` 收发消息

```bash title="mosquitto_sub — 共享订阅 + No Local"
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-1 -V mqttv5 \
  -t '$share/ingestors/sensors/+/telemetry' \
  --no-local
```

```bash title="mosquitto_pub — MQTT 5.0 属性与消息过期"
mosquitto_pub -h 127.0.0.1 -p 1883 -i sensor-01 -V mqttv5 -q 1 \
  -t 'sensors/floor-1/telemetry' \
  -m '{"temp":22.4}' \
  -D publish content-type 'application/json' \
  -D publish payload-format-indicator 1 \
  -D publish message-expiry-interval 60 \
  -D publish user-property traceId abc-123
```

## 4. 关键参数、原因码与互操作矩阵 {#mqtt-reference}

### 关键协议参数与投递丢失指标

| 配置键 / 指标 | 默认值 / 类型 | 用途 |
| --- | --- | --- |
| `jmqx.broker.maxQos` | `2` | MQTT 5.0 `CONNACK` 通告的 QoS 上限（`< 2` 时下发 `MAXIMUM_QOS`）。 |
| `jmqx.broker.publish.noLocalEnabled` | `false` | 遗留全局自发自收抑制开关。建议保持 `false` 以符合 MQTT 规范；MQTT 5.0 `NL=1` 始终生效。 |
| `jmqx.broker.session.persistentExpirySeconds` | `604800` | MQTT 3.1.1 `cleanSession=0` 会话默认过期秒数（`0` 表示永不过期）。 |
| `jmqx.broker.maxSubscriptionsPerClient` | `1000` | 单个客户端最大订阅数。 |
| `jmqx.broker.maxWillPayloadBytes` | `1048576` | 最大遗嘱载荷字节数（`1 MiB`），超限将在 `CONNECT` 阶段拒绝。 |
| `jmqx.will.persist.enabled` | `true` | 是否将遗嘱消息持久化至 RocksDB（`cf_will`）。 |
| `jmqx_broker_publish_dropped_not_writable` | Gauge | 因慢订阅者 socket 缓冲区满而丢弃的 QoS 0 消息数。 |
| `jmqx_broker_inflight_abandoned_after_retries` | Gauge | 重试耗尽后被放弃的 QoS 1/2 消息数（同时记录 `WARNING` 日志）。 |
| `jmqx_cluster_frames_dropped_slow_peer` | Gauge | 单条带队列达到上限（`10000`）后丢弃的跨节点转发帧数。 |

### MQTT 5.0 原因码速查

| 原因码 | 名称 | JMQX 触发场景 |
| --- | --- | --- |
| `0x00` | Success / Normal Disconnection | 正常 `CONNACK`、`SUBACK`（QoS 0）、`UNSUBACK` 以及正常 `DISCONNECT`。 |
| `0x04` | Disconnect with Will Message | 客户端主动断开并要求 JMQX 发布已注册遗嘱。 |
| `0x82` | Protocol Error | `PUBLISH` 使用空主题名，或在已连接 socket 上发送第二次 `CONNECT`（随后关闭连接）。 |
| `0x87` | Not Authorized | 遗嘱主题未通过 `PUBLISH` ACL 时拒绝 `CONNECT`（MQTT 3.1.1 返回码 `5`），或拒绝 `PUBLISH`/`SUBSCRIBE`。 |
| `0x8B` | Server Shutting Down | 节点执行平滑摘流（`POST /api/v2/node/drain`）时下发给存量 MQTT 5.0 客户端。 |
| `0x8E` | Session Taken Over | 同名 `clientId` 新连接建立时下发给旧 MQTT 5.0 连接。 |
| `0x8F` | Topic Filter Invalid | `SUBACK` 中表示非法主题过滤器（MQTT-4.7.3 / 4.8.2）或非法 `$share` 子过滤器。 |
| `0x92` | Packet Identifier Not Found | 收到未知报文 ID 的 `PUBREL` 时在 `PUBCOMP` 中返回。 |
| `0x9E` | Shared Subscriptions Invalid Group | `SUBACK` 中表示非法 `$share` 共享组名。 |

### 第三方客户端 CI 互操作矩阵

以下互操作套件均在 JMQX 的 GitHub Actions CI（`build-and-test` 与 `interop-and-containers` 任务）中持续验证：

| 客户端库 / 工具 | 传输与协议版本 | 已验证能力 |
| --- | --- | --- |
| **Eclipse Paho MQTT v3 & v5（`1.2.5`，Java）** | TCP + WebSocket（v3.1.1 & v5.0） | QoS 0/1/2、跨版本 v3↔v5 互通、属性透传、`noLocal`、`retainAsPublished`、保留消息重放/清空、`$SYS` 隔离、`$share`、离线 QoS 1 队列、遗嘱、会话接管。 |
| **Node.js MQTT.js `5.x`** | TCP + WebSocket（v3.1.1 & v5.0） | MQTT 5.0 TCP QoS 0/1/2 + 属性、WS QoS 1 + `userProperties`、MQTT 3.1.1 QoS 1、`$share` 负载均衡、保留消息重放/清空、`noLocal`、异常断连触发遗嘱。 |
| **Mosquitto CLI（`mosquitto_pub` / `mosquitto_sub`）** | TCP（v3.1.1 & v5.0） | MQTT 3.1.1 QoS 1（含空 `clientId` 自动分配）、MQTT 5.0 QoS 0/1/2、User Properties、保留消息重放/清空、`$share`、`$SYS` 发布保护与通配符隔离。 |

## 5. 已知边界与暂未支持特性 {#mqtt-boundaries}

:::warning[诚实的协议与运行时边界说明]
在基于 MQTT 5.0 设计安全方案或客户端假设之前，请先查阅下表中的暂未支持项与硬边界。
:::

| 能力项 | 当前状态 | 说明与替代方案 |
| --- | --- | --- |
| **增强认证（`AUTH` 报文 `0xF0`）** | 未实现 | 暂不支持 SCRAM/SASL 多步 `AUTH` 协商。请使用 MQTTS/WSS 下的用户名密码认证或认证链中的 HTTP/JWT Token 校验。参见[认证](../features/authentication.md)。 |
| **mTLS 客户端证书 CN 认证** | 尚未接入 | 当前 TLS 仅配置服务端 PEM 证书（`certChainFile` / `privateKeyFile` / `privateKeyPassword`）。若需基于客户端证书映射身份，请暂在可信反向代理/网关层终结 mTLS。 |
| **Server Keep Alive 覆盖** | 未启用 | JMQX 尊重客户端协商的 KeepAlive 值，不会在 `CONNACK` 中下发全局覆盖值。 |
| **`$SYS/` 与 `$share/` 客户端发布** | 禁止（含超级用户） | 严禁任何客户端向 `$SYS/` 或 `$share/` 前缀主题发布消息，防止伪造控制台 `$SYS/dashboard` 监控数据。 |
| **`$` 主题与根通配符（MQTT-4.7.2-1）** | 按规范隔离 | 以 `$` 开头的主题（如 `$SYS/...`）永远不会被顶层 `#` 或 `+` 匹配，需显式订阅如 `$SYS/#`。 |
| **Alpine / `musl` Linux Fat JAR** | 不支持 | 预构建 Fat JAR（`87 MB`）仅包含 glibc Linux（`amd64`/`arm64`）、macOS 与 Windows 的 RocksDB 原生库。请使用官方 glibc 镜像（`ghcr.io/lcwseven/jmqx`），或在 Alpine 上从源码构建。 |

:::note[Eclipse Paho v5 `1.2.5` 的 `RECEIVE_MAXIMUM` 兼容说明]
Eclipse Paho MQTT v5 `1.2.5` 会以有符号短整型解码 `CONNACK` 属性 `0x21`（`Receive Maximum`），导致 `65535`（`0xFFFF`）变成 `-1` 并在每次发布时报错 `MqttException(32202)`。依据 MQTT 5.0 §3.2.2.3.3，JMQX 在默认值为 `65535` 时会省略该属性，既保留完整并发容量又确保与 Paho 正常互通。
:::
