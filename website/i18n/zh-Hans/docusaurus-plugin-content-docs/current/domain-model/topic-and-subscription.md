---
sidebar_position: 3
title: "主题与订阅"
description: "掌握 JMQX 的 MQTT 主题语法、校验错误码、通配符匹配规则、$SYS/ 与 $share/ 隔离机制、MQTT 5.0 订阅选项以及主题设计最佳实践。"
---

**主题（Topic）** 是用于解耦发布者与订阅者的 UTF-8 层级字符串。**订阅（Subscription）** 则将主题过滤器（可含通配符）及其投递选项绑定到客户端会话上。

本文详细介绍 JMQX 的主题校验错误码、通配符匹配语义、系统与共享命名空间隔离、MQTT 5.0 订阅选项以及主题层级设计建议。

## 什么是主题（Topic）与通配符？

可以把 MQTT 主题想象成电脑里的**文件夹路径**——例如 `factory/shanghai/line-1/temp`。发布者把消息放进具体路径，订阅者则可以精确监听某个路径，或者使用通配符批量监听：

- **`+`（单层通配符）**匹配**一个**文件夹层级：`factory/+/line-1/temp` 可匹配 `factory/shanghai/line-1/temp` 与 `factory/beijing/line-1/temp`，但不会匹配 `factory/shanghai/area-a/line-1/temp`。
- **`#`（多层通配符）**位于过滤器末尾，匹配**之后所有**层级：`factory/shanghai/#` 会覆盖上海工厂下的全部上报主题。

<DocDiagram name="topic-wildcards" />

## 主题语法与校验错误码

主题使用 `/` 作为层级分隔符（如 `factory/shanghai/line-1/temp`），区分大小写，支持 UTF-8 字符，但严禁包含空字符（`U+0000`）。

对于非法主题或过滤器，JMQX 按规范返回标准 MQTT 5.0 原因码：

| 操作 | 非法输入示例 | JMQX 响应 / 处理动作 |
| --- | --- | --- |
| `PUBLISH` | 空主题名 `""` | `DISCONNECT (0x82 Protocol Error)` |
| `PUBLISH` | 含有通配符（`+` 或 `#`）或 `U+0000` | 按协议错误拒绝（`0x82` / 关闭通道） |
| `PUBLISH` / `WILL` | 以 `$SYS/` 或 `$share/` 开头 | **禁止所有客户端发布（包括超级用户）**（`AclDecision.DENY`；遗嘱在 `CONNECT` 阶段被拒绝） |
| `SUBSCRIBE` | 非法过滤器语法（如 `""`、`a/#/b`、`a/b+`、`U+0000`） | `SUBACK (0x8F Topic Filter Invalid)` |
| `SUBSCRIBE` | 非法 `$share/{group}/{filter}` 格式或空的 `{group}` / `{filter}` | `SUBACK (0x9E Shared Subscriptions Not Supported)` 或 `0x8F`（底层过滤器非法） |
| `SUBSCRIBE` | 超出 `jmqx.broker.maxSubscriptionsPerClient`（默认 `1000`） | 拒绝该订阅并记录告警日志 |

:::note 过滤器精确校验规则
- 单层通配符 `+` 必须独占整个层级（`a/+/c` 合法，`a/b+c` 非法）。
- 多层通配符 `#` 必须位于末尾且独占整个层级（`a/#`、`#` 合法，`a/#/c`、`a/b#` 非法）。
- 前导或尾随 `/` 会产生空层级：`/a/b` 包含三个层级（`""`、`"a"`、`"b"`），与 `a/b` 并不相同。
:::

## 通配符匹配对照表

JMQX 同时支持单层通配符（`+`）与多层通配符（`#`）：

| 主题过滤器 | 发布主题 | 是否匹配 | 原因说明 |
| --- | --- | --- | --- |
| `sport/tennis/player1` | `sport/tennis/player1` | 是 | 精确匹配 |
| `sport/tennis/+` | `sport/tennis/player1` | 是 | `+` 匹配单个层级 |
| `sport/tennis/+` | `sport/tennis/player1/ranking` | 否 | `+` 只能匹配一个层级 |
| `sport/tennis/+` | `sport/tennis/` | 是 | `+` 可匹配空层级 |
| `sport/tennis/#` | `sport/tennis` | 是 | `#` 同时覆盖父层级本身 |
| `sport/tennis/#` | `sport/tennis/player1/ranking` | 是 | `#` 可匹配多个层级 |
| `+/+` | `/finance` | 是 | 第一个 `+` 匹配空层级 `""` |
| `/+` | `/finance` | 是 | 前导 `/` 精确对应 |
| `+` | `/finance` | 否 | 层级数不匹配（2 层 vs 1 层） |
| `#` | `factory/line1/temp` | 是 | 根 `#` 匹配所有非 `$` 开头主题 |
| `#` | `$SYS/brokers/stats` | **否** | 根 `#` 绝不匹配 `$` 前缀主题（MQTT-4.7.2-1） |
| `+/brokers/stats` | `$SYS/brokers/stats` | **否** | 根 `+` 绝不匹配 `$` 前缀主题（MQTT-4.7.2-1） |
| `$SYS/#` | `$SYS/brokers/stats` | 是 | 必须显式以 `$SYS/` 开头（仍受 ACL 约束） |

## `$SYS/` 与 `$share/` 命名空间隔离

以 `$` 开头的主题属于 Broker 内部语义保留空间，受到严格隔离：

- **通配符隔离（MQTT-4.7.2-1）**：根级 `#` 和 `+` **绝不会**匹配 `$SYS/`、`$share/` 等 `$` 前缀主题。订阅系统指标时必须显式以 `$SYS/...` 开头。
- **全面禁止客户端发布**：任何客户端——**即使拥有超级用户权限**——都无法向 `$SYS/` 或 `$share/` 发布消息（`MqttProtocolSupport.isClientPublishForbidden`）。试图将遗嘱主题设为 `$SYS/` 或 `$share/` 同样会在 `CONNECT` 阶段被拒绝。
- **控制台实时流边界**：管理控制台的实时数据连接使用 `admin-<random>` 身份，仅允许订阅 `$SYS/dashboard/` 之下的数据流，且永不发布消息。
- **共享订阅命名空间**：`$share/{group}/{filter}` 会将匹配消息在 `{group}` 组内成员间分发，而非广播给每个订阅者。关于均衡策略、`maxSubscribersPerGroup`（`1000`）与慢消费者剔除（`slowConsumerStrikeThreshold: 3`），请参阅 [共享订阅](../features/shared-subscriptions.md)。

## MQTT 5.0 订阅选项

`SubscriptionProcessor` 会完整解析并保存全部四项 MQTT 5.0 订阅选项：

| 选项 | 取值 | JMQX 行为 |
| --- | --- | --- |
| **No Local（`NL`）** | `0` / `1` | 设为 `1` 时，Broker 绝不会把客户端自己发布的 `PUBLISH` 回传给该订阅。**在 MQTT 5.0 中始终生效**，不受 `noLocalEnabled` 影响。 |
| **Retain As Published（`RAP`）** | `0` / `1` | 设为 `1` 时，出站转发保留原始消息的 `RETAIN` 标志，而不是在实时投递时将其清零。 |
| **Retain Handling（`RH`）** | `0` / `1` / `2` | `0`：每次 `SUBSCRIBE` 都发送保留消息（默认）。`1`：**仅**在订阅此前不存在时发送。`2`：`SUBSCRIBE` 时绝不发送保留消息。 |
| **Subscription Identifier（`SubId`）** | 变长整数 `>= 1` | 匹配出站 `PUBLISH` 时原样回传，便于客户端按 ID 分发而无需重复匹配主题正则。 |

### `noLocalEnabled` 与 MQTT 5.0 `No Local` 的关系

在 `jmqx-app/src/main/resources/config/broker.yaml` 中：

```yaml
jmqx:
  broker:
    # 全局回环抑制开关（默认 false，遵循标准 MQTT）。
    publish:
      noLocalEnabled: false
    # 单客户端允许的最大订阅数量（默认 1000）。
    maxSubscriptionsPerClient: 1000
```

- `noLocalEnabled: false`（**默认**，标准 MQTT）：MQTT 3.1.1 客户端以及 `NL=0` 的 MQTT 5.0 订阅可收到自己发布的消息；`NL=1` 的 MQTT 5.0 订阅始终抑制回环。
- `noLocalEnabled: true`：对**所有**协议与订阅强制开启全局回环抑制，覆盖 `NL=0` 与 MQTT 3.1.1 行为。仅在存量业务强依赖该行为时开启。

## 主题设计模式与反模式

### 推荐设计模式

- **按“粗到细”组织租户/站点/设备层级**：例如 `tenant/{tenantId}/site/{siteId}/device/{deviceId}/telemetry`，既方便 ACL 模板复用，也利于前缀订阅。
- **遥测上行与指令下行分离**：分别使用 `devices/{id}/telemetry` 与 `devices/{id}/cmd`，使发布/订阅权限规则清晰最小化。
- **用 `$share/` 扩展后端消费组**：不要让单一服务订阅 `telemetry/#`，而应启动无状态 worker 池订阅 `$share/ingestors/tenant/+/+/telemetry` 实现水平扩缩容。
- **保持合理深度**：一般 4～7 层最能在可读性、ACL 粒度与路由树内存之间取得平衡。

### 应避免的反模式

- **无意义的前导斜杠**：`/factory/line1/temp` 会额外制造一个空根层级，容易与订阅 `factory/line1/temp` 的客户端失配。
- **把高基数时间戳或数值拼进主题**：`sensor/2027-01-02T13:20:01Z/temp/23.4` 会撑爆路由树并破坏保留消息覆盖语义；动态字段应放进 JSON/Protobuf 载荷。
- **大规模集群下让单客户端订阅 `#`**：容易形成单点热点瓶颈，应缩小过滤范围或配合 `$share/` 组消费。
- **触及 `maxSubscriptionsPerClient` 上限**：单个客户端逐一订阅数千个叶子主题（`device/1`..`device/2000`）会在超过 `1000` 条后失败，应改用通配符（`device/+`）或按多个 worker 会话分片。

## 关联文档

- [共享订阅](../features/shared-subscriptions.md) — `$share/{group}/{filter}` 的均衡策略、数量限制与慢消费者剔除。
- [保留消息与遗嘱](../features/retained-and-will.md) — `RH=0/1/2` 与保留消息存储的交互细节。
- [授权控制（ACL）](../features/authorization.md) — 如何精确限制主题发布/订阅权限。
- [消息与 QoS](message-and-qos.md) — 匹配订阅后如何执行 QoS 封顶与 `SubId` 回传。
