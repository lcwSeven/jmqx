---
sidebar_position: 7
title: "SQL 规则引擎"
description: "基于无锁、无反射编译 AST 的 JMQX SQL 规则引擎，支持多主题 FROM、惰性 JSON 解析、原子热替换与隔离式微批 Sink，实时完成 MQTT 消息过滤、富化与路由。"
---

JMQX SQL 规则引擎在 Broker 进程内将 SQL 编译为无反射 AST，对入站 MQTT `PUBLISH` 消息执行实时匹配，并将命中的事件异步投递至彼此隔离的微批 Sink。无需为每条简单规则额外维护一套外部流计算集群。

## 热路径架构与惰性解析 {#architecture}

消息发布时，引擎通过 `AtomicReference` 读取不可变快照 `CompiledSnapshot`。规则增删改会以原子替换完成，因此发布线程永远不会被管理操作阻塞：

```mermaid
flowchart LR
    A["MQTT PUBLISH"] --> B{"存在已启用规则?"}
    B -->|"否"| Z["直接跳过（零开销）"]
    B -->|"是"| C["Tier 1: 精确主题哈希表"]
    C --> D["Tier 2: 通配符过滤列表扫描"]
    D -->|"未命中"| Z
    D -->|"主题命中"| E["RuleEvalContext (惰性 JSON 解析)"]
    E --> F{"WHERE 表达式求值"}
    F -->|"false"| Z
    F -->|"true"| G["SELECT 投影 → RuleActionEvent"]
    G --> H["O(1) 非阻塞投递至隔离微批 Sink"]
```

- **两级主题索引**：不包含 `+` 或 `#` 的精确主题直接通过哈希表 `O(1)` 查找；包含通配符的过滤表达式保存在紧凑列表中，仅在存在通配符规则时扫描。
- **惰性 JSON 解析优化**：`RuleEvalContext` 对每条消息最多只用 Jackson 解析一次原始载荷，且**仅在** SQL 引用了 `payload`、`payload.*` 或 `SELECT *` 时触发。只基于元数据（`topic`、`clientid`、`username`、`qos`、`retain`、`timestamp`、`user_properties`）筛选的规则会完全跳过 JSON 解析。
- **非阻塞分发**：命中的 `RuleActionEvent` 通过 `offer(...)` 放入各 Sink 独立的有限队列，确保慢 Webhook 或慢数据库不会拖住 Broker 的 Netty EventLoop。

## SQL 语法与多主题 `FROM` {#syntax}

```sql
SELECT <items>
FROM "<filter1>" [, "<filter2>", ...]
[WHERE <expression>]
```

- **`SELECT`**：支持 `*`、字段路径（如 `payload.temp`）、表达式及可选 `AS <alias>`。省略 `AS` 时，字段路径取末段作为输出键名（`payload.temp` → `temp`），未命名表达式使用 `col_<index>`。
- **`FROM`**：支持一个或多个以逗号分隔的 MQTT 主题过滤器（支持 `+` 和 `#` 通配符）。建议使用双引号包裹主题过滤器，解析器也兼容裸标识符。**多主题 `FROM`** 可以用一条规则聚合多个相关主题流，无需重复创建多份 Sink 连接：

```sql
SELECT clientid, topic, payload.temp AS temp
FROM "sensors/+/data", "factory/line-a/+/telemetry"
WHERE payload.temp > 80
```

- **`WHERE`**：可选的布尔过滤表达式；省略时，所有命中 `FROM` 主题的消息都会执行投影并投递。

## 支持的运算符与解析限制 {#operators-and-limits}

| 类别 | 支持语法 | 说明与边界行为 |
| --- | --- | --- |
| **逻辑运算** | `AND`, `OR`, `NOT` | `AND` 与 `OR` 支持短路求值。 |
| **比较运算** | `=`, `!=`, `<>`, `>`, `>=`, `<`, `<=` | 数值按 `double` 比较；`null` 小于任意非 `null` 值。 |
| **集合匹配** | `IN (...)`, `NOT IN (...)` | 判断左侧值是否匹配括号内任一表达式结果。 |
| **模式匹配** | `LIKE`, `NOT LIKE` | SQL 通配符 `%`（任意字符序列）与 `_`（单个字符）；编译为带 `DOTALL` 标志的缓存正则。 |
| **空值判断** | `IS NULL`, `IS NOT NULL` | 判断字段或表达式结果是否为 `null`。 |
| **算术运算** | `+`, `-`, `*`, `/` | 支持一元负号；任一操作数为字符串时 `+` 执行拼接；除数为 `0` 时返回 `null`。 |
| **嵌套深度上限** | `MAX_DEPTH = 256` | 限制括号、`NOT`、一元负号与函数参数的嵌套层级，防止 `StackOverflowError`。超限规则在编译期直接拒绝（HTTP `400`）。 |
| **正则编译缓存** | `MAX_CACHED_PATTERNS = 1024` | `java.util.regex.Pattern` 仅编译一次并缓存复用；非法正则表达式会安全求值为 `false`（未命中），不会导致整条规则报错中断。 |

## 内置事件上下文字段 {#context-fields}

| 字段 | 类型 | 说明 | 是否触发 JSON 解析 |
| --- | --- | --- | --- |
| `clientid` *（或 `clientId`）* | `String` | 发布消息的客户端 ID。 | 否 |
| `username` | `String` | 已认证的 MQTT 用户名（可能为 `null`）。 | 否 |
| `topic` | `String` | 消息实际发布的 MQTT 主题。 | 否 |
| `qos` | `Integer` | 消息 QoS 等级（`0`、`1`、`2`）。 | 否 |
| `retain` | `Boolean` | 是否携带 Retain 保留标志。 | 否 |
| `timestamp` | `Long` | Broker 接收消息的毫秒级时间戳。 | 否 |
| `payload` | `Object` / `Array` / `String` | 合法 JSON 对象或数组时返回解析后的结构，否则返回 UTF-8 字符串。 | 是 |
| `payload.a.b` | 任意 JSON 值 | 嵌套对象路径或数字数组下标（如 `payload.readings.0`）。缺失路径返回 `null`。 | 是 |
| `user_properties` / `headers` | `Map<String, String>` | `PUBLISH` 报文携带的全部 MQTT 5 User Properties。 | 否 |
| `user_properties.<key>` / `headers.<key>` | `String` | 按键读取指定的 MQTT 5 User Property。 | 否 |

:::tip[超高吞吐场景下善用元数据规则]
如果规则仅用于审计 QoS 2 流量、保留消息或 MQTT 5 `headers.<key>` 标签，请不要在 `SELECT` 和 `WHERE` 中引用 `payload` 或 `*`，引擎可彻底跳过每条消息的 Jackson `JsonNode` 树分配。
:::

## 内置函数 {#functions}

全部 10 个内置函数均在编译后的 AST 中直接执行，无任何反射开销：

| 函数 | 签名 | 返回行为 |
| --- | --- | --- |
| `upper` | `upper(x)` | 按 `Locale.ROOT` 转为大写；输入为 `null` 时返回 `null`。 |
| `lower` | `lower(x)` | 按 `Locale.ROOT` 转为小写；输入为 `null` 时返回 `null`。 |
| `trim` | `trim(x)` | 去除首尾空白字符；输入为 `null` 时返回 `null`。 |
| `strlen` | `strlen(x)` | 返回字符长度（`long`）；输入为 `null` 时返回 `0`。 |
| `coalesce` | `coalesce(a, b, ...)` | 返回首个非 `null` 参数；全部为 `null` 时返回 `null`。 |
| `abs` | `abs(n)` | 返回绝对值（`double`）；非数值返回 `null`。 |
| `round` | `round(n [, digits])` | 1 个参数四舍五入为整数（`long`）；2 个参数保留 `digits` 位小数（`double`）。 |
| `concat` | `concat(a, b, ...)` | 将所有非 `null` 参数拼接为单个 `String`。 |
| `regex_match` | `regex_match(text, pattern)` | 使用缓存正则执行子串匹配（`Matcher.find()`）；参数为空或正则非法时返回 `false`。 |
| `json_encode` | `json_encode(x)` | 将任意值、Map 或 List 序列化为 JSON 字符串；失败时返回 `null`。 |

## 典型 IoT SQL 实战配方 {#recipes}

### 1. 多主题高温告警与字段标准化

```sql
SELECT
  clientid,
  topic,
  round(payload.temp, 1) AS temp_c,
  coalesce(payload.unit, 'C') AS unit,
  upper(coalesce(payload.zone, 'unknown')) AS zone
FROM "sensors/+/data", "hvac/+/telemetry"
WHERE payload.temp > 80 AND payload.status != 'maintenance'
```

### 2. 纯元数据审计（零 JSON 解析）

```sql
SELECT clientid, username, topic, qos, retain, timestamp
FROM "commands/#"
WHERE qos >= 1 AND retain = false
```

### 3. MQTT 5 User Property 路由与主题正则匹配

```sql
SELECT
  clientid,
  headers.tenant AS tenant,
  concat(headers.tenant, ':', clientid) AS route_key,
  json_encode(payload.metrics) AS metrics_json
FROM "edge/+/events"
WHERE headers.env IN ('prod', 'staging')
  AND regex_match(topic, '^edge/gw-[0-9]+/events$')
  AND payload.error IS NOT NULL
```

### 4. 电压跌落阈值计算（算术与 `abs`）

```sql
SELECT
  clientid,
  round(payload.voltage_drop, 2) AS drop_v,
  round(payload.delta_c * 1.8 + 32, 1) AS delta_f
FROM "fleet/+/battery"
WHERE abs(payload.voltage_drop) >= 0.45
  AND clientid NOT LIKE 'sim-%'
```

## 规则生命周期、REST API 与覆盖优先级 {#lifecycle}

规则支持通过声明式 YAML、管理控制台或 REST API v2 三种方式管理：

### 声明式配置（`config/rules.yaml`）

启动时可通过 `-Djmqx.rules.file=/path/to/rules.yaml` 指定外部规则文件（始终先读取 classpath 下的 `config/rules.yaml`）：

```yaml title="config/rules.yaml"
jmqx:
  rules:
    enabled: true
    definitions:
      - id: high_temp_alert
        sql: SELECT clientid, topic, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp > 80
        enabled: true
        sinks:
          - id: s1
            type: republish
            topic: alerts/${clientid}
            qos: 1
            retain: false
```

### 通过 REST API v2 动态管理

```bash
# 查询运行中的规则及规则/Sink 维度指标
curl -u admin:"$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/rules

# 创建或更新规则（先编译校验，通过后才替换并复制）
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \
  -H 'Content-Type: application/json' \
  -d '{
    "id": "high_temp_alert",
    "sql": "SELECT clientid, topic, payload.temp AS temp FROM \"sensors/+/data\" WHERE payload.temp > 80",
    "enabled": true,
    "sinks": [
      { "id": "s1", "type": "log" }
    ]
  }'

# 删除规则
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/rules/high_temp_alert
```

:::important[原子校验与优先级规则]
- **先编译再切换（Compile-Before-Swap）**：全量替换（`replaceRules`）会先编译所有规则再替换活跃集合；`POST /api/v2/rules` 也会在分配真实 Sink 或向集群复制之前先调用 `RuleSqlParser.parse(...)` 校验 SQL。只要有 1 条 SQL 非法，接口会直接返回 HTTP `400`（`{"error":"invalid sql","message":"..."}`），现有生效规则不会被清空。
- **持久化优先原则**：通过管理控制台或 `/api/v2/rules` 写入的规则持久化在 RocksDB 的 `cf_admin` 列族中，其优先级**高于** `config/rules.yaml` 或 `-Djmqx.rules.file` 中同 `id` 的声明式默认规则。启动时，`DeclarativeRuleLoader` 会跳过 `cf_admin` 中已存在的同名 `id`。
:::

## 运维与延伸阅读 {#operations}

- **监控规则指标**：`GET /api/v2/rules` 会返回每条规则的 `evaluated`、`matched`、`failed` 计数及各个 Sink 的投递统计。请参阅[可观测性与管理控制台](../deployment-and-ops/observability-and-console.md)。
- **集群同步**：集群模式下，通过 `/api/v2/rules` 提交的增删改操作会自动复制到各节点。请参阅[集群拓扑](../domain-model/cluster-topology.md)。
- **配置 Sink 与桥接**：继续阅读[数据集成](./data-integration.md)了解内置 Sink 与消息桥接；如需使用 Java 开发自定义 Sink，请参阅[SPI 插件开发](./spi-plugins.md)。
- **完整接口与配置**：查阅交互式 [REST API 参考](/api)与[配置参考](../best-practices/configuration-reference.md)。
