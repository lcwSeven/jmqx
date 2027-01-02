---
sidebar_position: 2
title: "MQTT 3.1.1 & 5.0 协议特性"
description: "JMQX 完整兼容 MQTT 3.1.1 并支持核心 MQTT 5.0 特性，覆盖可靠投递、会话恢复、流量控制、主题别名、订阅选项、属性透传与遗嘱消息，让设备端与服务端开发更简单、可控。"
---

JMQX 完整兼容 MQTT 3.1.1 并支持核心 MQTT 5.0 特性，覆盖可靠投递、会话恢复、流量控制、主题别名、订阅选项、属性透传与遗嘱消息，让设备端与服务端开发更简单、可控。

## 协议能力矩阵 {#mqtt-matrix}

下表从开发者视角汇总了 JMQX 支持的主要协议能力、版本差异以及常见使用场景：

| 特性 | MQTT 3.1.1 | MQTT 5.0 | 作用与使用场景 |
| --- | --- | --- | --- |
| QoS 0 / 1 / 2 | ✓ | ✓ | 按业务可靠性选择：遥测用 QoS 0，指令/状态用 QoS 1，关键事务用 QoS 2；可通过 `jmqx.broker.maxQos`（默认 `2`）限制全局上限 |
| Clean Start 与会话过期 | Clean Session | ✓ | 控制断线后是否保留订阅与离线消息；MQTT 5.0 支持设为 `0`（立即清理）、有限秒数或 `0xFFFFFFFF`（永不过期） |
| 服务端分配 Client ID | ✓（`cleanSession=true` 时支持空 ID） | ✓ | MQTT 3.1.1 下当 `cleanSession=true` 且 `clientId` 为空时自动分配唯一 ID（§3.1.3.1）；MQTT 5.0 下还会随 `CONNACK` 返回分配的 Client ID |
| 动态心跳 KeepAlive | ✓ | ✓ | 自动按客户端协商心跳的 1.5 倍（向上取整）检测失联连接，兼顾省电与快速掉线感知 |
| 主题别名（Topic Alias） | — | ✓ | 用短整数替代重复的长主题名（每连接默认最多 64 个），显著降低窄带/蜂窝网络流量 |
| 接收上限（Receive Maximum） | — | ✓ | 按客户端声明的并发窗口控制 QoS 1/2 投递节奏；超出窗口的消息自动排队并在收到确认后顺序补发，防止压垮慢设备 |
| 最大报文大小（Maximum Packet Size） | — | ✓ | 自动跳过超过客户端声明上限的下行报文，保护内存受限的嵌入式设备 |
| 遗嘱延迟（Will Delay Interval） | — | ✓ | 网络短暂抖动时延迟发送离线告警，设备在窗口期内重连即可自动取消误报 |
| 消息过期（Message Expiry Interval） | — | ✓ | 为离线消息和保留消息设置 TTL，避免设备重连后收到早已失效的旧指令或旧读数 |
| 订阅选项（NL / RAP / RH / SubId） | — | ✓ | 精细控制是否回投给自己、是否保留 `retain` 标记、新订阅如何获取保留消息，以及用订阅标识符区分匹配规则 |
| 应用属性透传 | — | ✓ | 原样转发 `User Properties`、`Payload Format Indicator`、`Content Type`、`Response Topic` 与 `Correlation Data`，方便实现请求/响应与链路追踪 |
| 断开原因码（Reason Code） | 断开不发遗嘱 | ✓ | 支持用 `0x04`（带遗嘱断开）主动触发遗嘱通知；节点维护排水时会向客户端下发 `0x8B`（服务器正在关闭），提示客户端重连到其他节点 |

## 遗嘱消息（Will Message）与延迟触发 {#mqtt-will}

遗嘱消息适合实现设备“异常离线告警”。客户端在连接时预先登记一条消息（主题、载荷、QoS、是否保留），当连接意外中断时由 Broker 代为发布。默认情况下 `jmqx.will.persist.enabled=true`，已登记的遗嘱会自动写入内置本地持久化存储。

- **正常断开**：MQTT 3.1.1 发送 `DISCONNECT`，或 MQTT 5.0 发送原因码 `0x00` 时，视为预期下线，Broker 不会发布遗嘱并会清理登记记录。
- **异常断线或带遗嘱断开（`0x04`）**：若设置了 `Will Delay Interval`，实际延迟取 `min(Will Delay, Session Expiry)`；如果设备在延迟窗口内重新连上，待发遗嘱会被立即取消，从而减少弱网抖动造成的误告警。
- **载荷大小保护**：遗嘱载荷超过 `jmqx.broker.maxWillPayloadBytes`（默认 `1 MB`）时，连接会在握手阶段直接被拒绝，避免单个客户端占用过多资源。

```bash title="bash（mosquitto_sub 示例：注册延迟遗嘱）"
mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \
  -D connect session-expiry-interval 300 \
  --will-topic 'devices/gw-01/status' \
  --will-payload '{"online":false}' \
  --will-qos 1 --will-retain \
  -D will will-delay-interval 30 \
  -t 'devices/gw-01/cmd'
```

## MQTT 5.0 订阅选项语义 {#mqtt-subopts}

使用 MQTT 5.0 时，可以在订阅时通过以下选项精确控制消息投递行为：

- **`No Local (NL=1)`**：当发布者与订阅者是同一个 `clientId` 时不回投给自己，适合双向同步主题避免消息回环。该订阅选项始终生效；另有全局开关 `jmqx.broker.publish.noLocalEnabled`（默认 `false`）可对所有客户端强制抑制回环——这不是 MQTT 标准行为，仅在依赖旧行为时开启。
- **`Retain As Published (RAP=1)`**：转发消息时保留原发布报文的 `retain` 标记位；设为 `0` 时，正常实时转发的消息会将 `retain` 置为 `false`，便于区分“实时新消息”和“历史保留状态”。
- **`Retain Handling (RH)`**：`0` = 每次 `SUBSCRIBE` 都下发匹配的保留消息；`1` = 仅在首次创建该订阅时下发；`2` = 从不下发保留消息。
- **`Subscription Identifier`**：为订阅绑定一个数字 ID 并随会话持久化，Broker 投递匹配消息时会带回该 ID，方便客户端按不同业务分支分发。

:::note[同 Client ID 重连时的会话保护]
MQTT 规定同一 `clientId` 同时只保留一个有效连接。设备在弱网下重连挤掉旧连接时，旧连接的延迟断连事件不会误删新连接的在线状态和订阅关系。
:::
