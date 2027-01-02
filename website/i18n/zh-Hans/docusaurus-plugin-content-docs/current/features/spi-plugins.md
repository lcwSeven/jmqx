---
sidebar_position: 5
title: "SPI 插件扩展开发（jmqx-spi）"
description: "无需修改 Broker 核心源码即可扩展 JMQX。零运行时依赖的 jmqx-spi 模块提供清晰的 Java 25 契约接口，通过 ServiceLoader 自动发现生命周期钩子、自定义消息桥接与批量 SQL 规则 Sink。"
---

无需修改 Broker 核心源码即可扩展 JMQX。零运行时依赖的 jmqx-spi 模块提供清晰的 Java 25 契约接口，通过 ServiceLoader 自动发现生命周期钩子、自定义消息桥接与批量 SQL 规则 Sink。

## 设计特性与隔离保证 {#spi-overview}

- **零运行时依赖**：插件工程仅需以 `provided` 作用域引入 `com.jmqx:jmqx-spi`。
- **无钩子零分配**：未注册任何 `BrokerLifecycleHook` 时，热路径直接跳过事件对象构造与载荷拷贝。
- **EventLoop 故障隔离**：单个钩子抛出的异常会被捕获并记录日志，不会影响 Broker 主链路流量。
- **异步微批执行**：自定义 `RuleSinkPlugin` 自动包装在 `SpiRuleSinkAdapter` 中（有界队列、虚拟线程消费、微批写入、重试与死信指标）。

## 1. 引入 Maven 依赖 {#spi-dependency}

```xml title="pom.xml"
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## 2. 扩展点与不可变事件 Record {#spi-contracts}

| SPI 接口 | ServiceLoader 描述文件 | 核心方法 |
| --- | --- | --- |
| `BrokerLifecycleHook` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | `name()`、`order()`、`onClientConnected`、`onClientDisconnected`、`onMessagePublished`、`close()` |
| `MessageBridgePlugin` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | `type()`、`create(Map)` → `SpiMessageBridge`（`publish`、`close`） |
| `RuleSinkPlugin` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | `type()`、`create(String sinkId, Map config)` → `SpiRuleSink`（`id`、`type`、`writeBatch`、`close`） |

| 不可变 Record | 字段清单 |
| --- | --- |
| `ClientConnectedEvent` | `clientId`、`username`、`clientIp`、`connectionType`、`protocolVersion`、`cleanStart`、`keepAliveSeconds`、`connectedAtMs` |
| `ClientDisconnectedEvent` | `clientId`、`username`、`clientIp`、`connectionType`、`graceful`、`cleanStart`、`disconnectedAtMs` |
| `MessagePublishedEvent` | `clientId`、`username`、`topic`、`byte[] payload`（防御性拷贝）、`qos`、`retain`、`publishedAtMs` |
| `SpiBridgeMessage` | `clientId`、`topic`、`byte[] payload`（防御性拷贝）、`qos`、`retain`、`publishedAtMs` |
| `SpiRuleActionEvent` | `ruleId`、`sourceTopic`、`clientId`、`Map data`、`matchedAtMs` |

## 3. 编写生命周期钩子与规则 Sink {#spi-example}

以下代码摘自仓库自带的可运行示例 [examples/spi-plugin-demo ↗](https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo)：

```java title="AuditLifecycleHook.java"
package com.jmqx.examples.spi;

import com.jmqx.spi.*;
import java.util.logging.Logger;

public final class AuditLifecycleHook implements BrokerLifecycleHook {
    private static final Logger LOG = Logger.getLogger(AuditLifecycleHook.class.getName());

    @Override public String name() { return "audit-lifecycle-hook"; }
    @Override public int order() { return 10; }

    @Override
    public void onClientConnected(ClientConnectedEvent event) {
        LOG.info(() -> "[AUDIT] connected clientId=" + event.clientId()
            + ", protocol=" + event.protocolVersion());
    }
}
```

```java title="ConsoleAlertRuleSinkPlugin.java"
package com.jmqx.examples.spi;

import com.jmqx.spi.*;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class ConsoleAlertRuleSinkPlugin implements RuleSinkPlugin {
    private static final Logger LOG = Logger.getLogger(ConsoleAlertRuleSinkPlugin.class.getName());

    @Override public String type() { return "console-alert"; }

    @Override
    public SpiRuleSink create(String sinkId, Map<String, Object> config) {
        String prefix = String.valueOf(config.getOrDefault("prefix", "[ALERT]"));
        return new SpiRuleSink() {
            @Override public String id() { return sinkId; }
            @Override public String type() { return "console-alert"; }
            @Override public void writeBatch(List<SpiRuleActionEvent> batch) {
                for (SpiRuleActionEvent event : batch) {
                    LOG.info(() -> prefix + " rule=" + event.ruleId() + " data=" + event.data());
                }
            }
        };
    }
}
```

在 `src/main/resources/META-INF/services/` 下注册实现类全限定名：

```bash title="META-INF/services/com.jmqx.spi.RuleSinkPlugin"
com.jmqx.examples.spi.ConsoleAlertRuleSinkPlugin
```

## 4. 编译挂载与规则注册 {#spi-run}

```bash
# 1. 本地安装 jmqx-spi 并打包示例插件
./mvnw -B -pl jmqx-spi -am -DskipTests install
./mvnw -B -f examples/spi-plugin-demo/pom.xml package

# 2. 将插件 JAR 放入 classpath 启动 JMQX（Windows 请将 ':' 换为 ';'）
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app/target/jmqx-app.jar:examples/spi-plugin-demo/target/jmqx-spi-plugin-demo-1.2.0.jar" \
  com.jmqx.JmqxApplication

# 3. 通过 REST API v2 注册使用自定义 Sink 的 SQL 规则
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \
  -H 'Content-Type: application/json' \
  -d '{
    "id": "demo_alert",
    "sql": "SELECT payload.temp AS temp, clientid FROM \"sensors/+/data\" WHERE payload.temp > 30",
    "enabled": true,
    "sinks": [
      { "id": "s1", "type": "console-alert", "prefix": "[HIGH-TEMP]" }
    ]
  }'
```

:::note[线程模型提示]
`BrokerLifecycleHook` 回调在 Broker 线程上同步执行，请将阻塞型数据库或 HTTP 调用异步投递到自定义线程池；自定义 `RuleSinkPlugin` 已由 `SpiRuleSinkAdapter` 自动调度到独立虚拟线程异步批处理。
:::
