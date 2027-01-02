---
sidebar_position: 9
title: "SPI 插件开发 (jmqx-spi)"
description: "通过零运行时依赖的 jmqx-spi Java 25 契约与 java.util.ServiceLoader 扩展 JMQX：实现生命周期钩子、自定义消息桥接与微批 SQL 规则 Sink，无需修改 Broker 核心代码。"
---

`jmqx-spi` 模块提供零运行时依赖的 Java 25 扩展契约，并基于 `java.util.ServiceLoader` 自动发现插件。研发团队无需修改 Broker 核心模块，只需将轻量插件 JAR 与 `jmqx-app.jar` 一起挂载到 classpath，即可接入审计钩子、私有消息队列或自定义微批 SQL 规则 Sink。

## 架构与热路径保证 {#architecture}

```mermaid
flowchart LR
    P["自定义插件 JAR (META-INF/services/*)"] --> SL["java.util.ServiceLoader"]
    SL --> H["BrokerLifecycleHook → BrokerHookRegistry"]
    SL --> B["MessageBridgePlugin → SpiMessageBridge"]
    SL --> S["RuleSinkPlugin → SpiRuleSinkAdapter"]
    H --> C["Broker 核心事件（未注册时零分配）"]
    B --> BR["出站消息桥接 (jmqx.bridge.types)"]
    S --> RE["SQL 规则引擎（有界队列 + 微批 + 重试）"]
```

- **零分配快路径**：当没有注册任何 `BrokerLifecycleHook` 时，`BrokerHookRegistry.isEmpty()` 返回 `true`，发布与连接热路径会完全跳过事件对象构建与字节数组拷贝。
- **确定性执行顺序**：生命周期钩子按 `order()` 升序执行（默认 `0`），优先级相同时按 `name()` 字母序排列。
- **异常隔离**：任意钩子抛出的异常都会被捕获并记录日志（`[SPI] hook ... failed`），确保 Broker EventLoop 稳定运行且不影响后续钩子。
- **非阻塞约束**：生命周期钩子直接运行在 Broker 线程上，请勿执行阻塞式网络或磁盘 I/O，务必卸载到自定义线程池；而规则 Sink 已经由 `SpiRuleSinkAdapter` 托管在独立异步虚拟线程中执行。

## Maven 依赖 {#dependency}

以 `provided` 作用域引入 `jmqx-spi`，保持插件 JAR 精简并直接复用 `jmqx-app.jar` 内置的契约类：

```xml title="pom.xml"
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## 三大扩展点 {#extension-points}

| SPI 接口 | 包名 | `META-INF/services/` 文件 | 核心方法 | 用途 |
| --- | --- | --- | --- | --- |
| `BrokerLifecycleHook` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | `name()`, `order()`, `onClientConnected(...)`, `onClientDisconnected(...)`, `onMessagePublished(...)`, `close()` | 监听客户端连接、消息发布与断开生命周期事件 |
| `MessageBridgePlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | `type()`, `create(Map<String, String>)` → `SpiMessageBridge` (`publish`, `close`) | 新增自定义出站消息桥接，通过 `jmqx.bridge.types` 引用 |
| `RuleSinkPlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | `type()`, `create(String sinkId, Map<String, Object> config)` → `SpiRuleSink` (`id`, `type`, `writeBatch`, `close`) | 新增自定义 SQL 规则批量 Sink（自动封装为 `SpiRuleSinkAdapter`） |

对于 `MessageBridgePlugin`，在 `jmqx.bridge.types` 中按大小写不敏感匹配 `type()`，并通过 `<type>.sourceTopicFilters` 配置专属主题过滤（未设置时回退到全局 `jmqx.bridge.topicFilters`）。对于 `RuleSinkPlugin`，`RuleSinkPluginLoader` 会自动将自定义 `SpiRuleSink` 包装进 `SpiRuleSinkAdapter`，零样板代码即可获得有界队列（`8192`）、虚拟线程消费、微批聚合（`128` / `50` ms）、退避重试（`2` 次）与死信指标。

## 不可变事件与消息 Record 类型 {#record-types}

全部 5 个 SPI 载荷均为不可变的 Java 25 `record` 类型。二进制 `byte[]` 载荷在构造**与**读取访问器时均执行防御性拷贝，防止插件篡改 Broker 共享状态；`SpiRuleActionEvent.data()` 会将 Map 封装为不可变副本。

| Record | 完整字段 | 不可变性保证 |
| --- | --- | --- |
| `ClientConnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `String protocolVersion`, `boolean cleanStart`, `int keepAliveSeconds`, `long connectedAtMs` | 全标量/不可变字段 |
| `ClientDisconnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `boolean graceful`, `boolean cleanStart`, `long disconnectedAtMs` | 全标量/不可变字段 |
| `MessagePublishedEvent` | `String clientId`, `String username`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` | 构造与 `payload()` 均执行 `byte[]` 防御性拷贝 |
| `SpiBridgeMessage` | `String clientId`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` | 构造与 `payload()` 均执行 `byte[]` 防御性拷贝 |
| `SpiRuleActionEvent` | `String ruleId`, `String sourceTopic`, `String clientId`, `Map<String, Object> data`, `long matchedAtMs` | 不可变 `LinkedHashMap` 副本 |

## 完整可运行示例（`RuleSinkPlugin`） {#example}

编写 `RuleSinkPlugin` 实现类：

```java title="src/main/java/com/example/jmqx/WebhookBatchPlugin.java"
package com.example.jmqx;

import com.jmqx.spi.RuleSinkPlugin;
import com.jmqx.spi.SpiRuleActionEvent;
import com.jmqx.spi.SpiRuleSink;

import java.util.List;
import java.util.Map;

public final class WebhookBatchPlugin implements RuleSinkPlugin {
    @Override
    public String type() {
        return "custom-alert";
    }

    @Override
    public SpiRuleSink create(String sinkId, Map<String, Object> config) {
        String prefix = String.valueOf(config.getOrDefault("prefix", "[ALERT]"));
        return new SpiRuleSink() {
            @Override
            public String id() {
                return sinkId;
            }

            @Override
            public String type() {
                return "custom-alert";
            }

            @Override
            public void writeBatch(List<SpiRuleActionEvent> batch) {
                for (SpiRuleActionEvent event : batch) {
                    System.out.println(prefix + " rule=" + event.ruleId() + " data=" + event.data());
                }
            }
        };
    }
}
```

在 `ServiceLoader` 描述文件中注册实现类全限定名：

```text title="src/main/resources/META-INF/services/com.jmqx.spi.RuleSinkPlugin"
com.example.jmqx.WebhookBatchPlugin
```

### 挂载插件启动并注册规则

将插件 JAR 与 `jmqx-app.jar` 一并放入 `-cp`（Linux/macOS 使用冒号 `:`，Windows PowerShell 使用分号 `;`）：

```bash title="Linux / macOS"
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app.jar:my-jmqx-plugin.jar" \
  com.jmqx.JmqxApplication
```

```powershell title="Windows PowerShell"
java -XX:+UseZGC -XX:+UseCompactObjectHeaders `
  --add-opens=java.base/java.util=ALL-UNNAMED `
  --add-opens=java.base/java.lang=ALL-UNNAMED `
  -cp "jmqx-app.jar;my-jmqx-plugin.jar" `
  com.jmqx.JmqxApplication
```

随后通过 REST API 注册指向自定义 Sink `type` 的 SQL 规则：

```bash
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \
  -H 'Content-Type: application/json' \
  -d '{
    "id": "demo_alert",
    "sql": "SELECT payload.temp AS temp, clientid FROM \"sensors/+/data\" WHERE payload.temp > 30",
    "enabled": true,
    "sinks": [
      { "id": "s1", "type": "custom-alert", "prefix": "[HIGH-TEMP]" }
    ]
  }'
```

:::tip[带单元测试的示例工程]
仓库中的 `examples/spi-plugin-demo` 提供了一个完整独立的 Maven 示例工程，包含 `AuditLifecycleHook`（`BrokerLifecycleHook`）与 `ConsoleAlertRuleSinkPlugin`（`RuleSinkPlugin`，类型 `"console-alert"`）。可执行 `./mvnw -B -pl jmqx-spi -am -DskipTests install && ./mvnw -B -f examples/spi-plugin-demo/pom.xml package` 进行本地构建与验证。
:::

## 排查清单与最佳实践 {#troubleshooting}

| 现象 | 常见原因 | 解决方案 |
| --- | --- | --- |
| 未知 Sink 类型回退为 `log` | 打包漏掉 `META-INF/services/com.jmqx.spi.RuleSinkPlugin`、插件 JAR 未加入 `-cp` 或 `type()` 拼写不一致 | 执行 `jar tf my-jmqx-plugin.jar` 检查描述文件，核对 `-cp` 分隔符（`:` 与 `;`），并排查启动日志中的 `[RULE][SPI]` 告警。 |
| 抛出 `ServiceConfigurationError` 或 `NoSuchMethodError` | 插件将不同版本的 `jmqx-spi` 打进了 Fat JAR | 为 `com.jmqx:jmqx-spi` 设置 `<scope>provided</scope>`，运行时统一使用 Broker 提供的契约版本。 |
| Broker 尾延迟升高 | 在 `BrokerLifecycleHook` 中执行了阻塞 I/O | 严禁在生命周期钩子内直接发起同步 HTTP、JDBC 或磁盘操作；请投递到有界异步线程池，或改用 `RuleSinkPlugin`。 |
| 日志提示 `plugin returned null sink` | `RuleSinkPlugin.create(...)` 返回了 `null` | 校验配置参数，缺失或非法时抛出明确异常，否则返回有效 `SpiRuleSink` 实例。 |

- **关联文档**：[SQL 规则引擎](./rule-engine.md)、[数据集成](./data-integration.md)、[配置参考](../best-practices/configuration-reference.md)与交互式 [REST API 参考](/api)。
