---
sidebar_position: 9
title: "SPI Plugins (jmqx-spi)"
description: "Extend JMQX without modifying broker core modules using the zero-dependency jmqx-spi Java 25 contracts and java.util.ServiceLoader for lifecycle hooks, custom message bridges, and batched SQL rule sinks."
---

The `jmqx-spi` module defines zero-runtime-dependency Java 25 contracts discovered automatically via `java.util.ServiceLoader`. Teams can attach audit hooks, integrate proprietary message queues, or ship custom batched SQL rule sinks as lightweight JARs placed alongside `jmqx-app.jar`.

## Architecture & Hot-Path Guarantees {#architecture}

```mermaid
flowchart LR
    P["Custom Plugin JAR (META-INF/services/*)"] --> SL["java.util.ServiceLoader"]
    SL --> H["BrokerLifecycleHook → BrokerHookRegistry"]
    SL --> B["MessageBridgePlugin → SpiMessageBridge"]
    SL --> S["RuleSinkPlugin → SpiRuleSinkAdapter"]
    H --> C["Broker Core Events (Zero-Alloc When Empty)"]
    B --> BR["Outbound Bridge (jmqx.bridge.types)"]
    S --> RE["SQL Rule Engine (Bounded Queue + Micro-Batch + Retries)"]
```

- **Zero-allocation fast path**: When no `BrokerLifecycleHook` implementations are registered, `BrokerHookRegistry.isEmpty()` returns `true` and the publish/connect hot path skips constructing event records and copying payload bytes completely.
- **Deterministic ordering**: Lifecycle hooks run in ascending `order()` priority (default `0`), with ties broken alphabetically by `name()`.
- **Exception isolation**: Exceptions thrown by any hook are caught and logged (`[SPI] hook ... failed`) so broker EventLoops remain healthy and subsequent hooks still run.
- **Non-blocking discipline**: Lifecycle hooks run on the broker thread; offload blocking network or disk I/O to your own executor. Rule sinks already run off-thread inside `SpiRuleSinkAdapter`.

## Maven Dependency {#dependency}

Declare `jmqx-spi` with `provided` scope so your plugin JAR stays small and binds to the runtime contracts bundled inside `jmqx-app.jar`:

```xml title="pom.xml"
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## Extension Points {#extension-points}

| SPI Interface | Package | `META-INF/services/` File | Key Methods | Purpose |
| --- | --- | --- | --- | --- |
| `BrokerLifecycleHook` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | `name()`, `order()`, `onClientConnected(...)`, `onClientDisconnected(...)`, `onMessagePublished(...)`, `close()` | Observe connect, publish, and disconnect lifecycle events |
| `MessageBridgePlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | `type()`, `create(Map<String, String>)` → `SpiMessageBridge` (`publish`, `close`) | Add custom outbound message bridges referenced by `jmqx.bridge.types` |
| `RuleSinkPlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | `type()`, `create(String sinkId, Map<String, Object> config)` → `SpiRuleSink` (`id`, `type`, `writeBatch`, `close`) | Add custom batched sinks referenced in SQL rule definitions (wrapped in `SpiRuleSinkAdapter`) |

For `MessageBridgePlugin`, match `type()` case-insensitively in `jmqx.bridge.types` and configure per-bridge topic filters via `<type>.sourceTopicFilters` (or fall back to the global `jmqx.bridge.topicFilters`). For `RuleSinkPlugin`, `RuleSinkPluginLoader` automatically wraps your `SpiRuleSink` inside `SpiRuleSinkAdapter`, giving it a bounded queue (`8192`), virtual-thread worker, micro-batching (`128` / `50` ms), retries (`2`), and dead-letter metrics with no boilerplate.

## Immutable Event & Message Records {#record-types}

All 5 SPI payloads are immutable Java 25 `record` types. Binary `byte[]` payloads are defensively copied on construction **and** on accessor invocation so plugins can never mutate shared broker state; `SpiRuleActionEvent.data()` wraps its map in an unmodifiable copy.

| Record | Exact Fields | Immutability Guarantee |
| --- | --- | --- |
| `ClientConnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `String protocolVersion`, `boolean cleanStart`, `int keepAliveSeconds`, `long connectedAtMs` | All scalar/immutable fields |
| `ClientDisconnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `boolean graceful`, `boolean cleanStart`, `long disconnectedAtMs` | All scalar/immutable fields |
| `MessagePublishedEvent` | `String clientId`, `String username`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` | Defensive `byte[]` copy on construct & `payload()` |
| `SpiBridgeMessage` | `String clientId`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` | Defensive `byte[]` copy on construct & `payload()` |
| `SpiRuleActionEvent` | `String ruleId`, `String sourceTopic`, `String clientId`, `Map<String, Object> data`, `long matchedAtMs` | Unmodifiable `LinkedHashMap` copy |

## Complete Runnable Example (`RuleSinkPlugin`) {#example}

Create a class implementing `RuleSinkPlugin`:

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

Register the fully qualified class name in `ServiceLoader`:

```text title="src/main/resources/META-INF/services/com.jmqx.spi.RuleSinkPlugin"
com.example.jmqx.WebhookBatchPlugin
```

### Launch with Plugin JAR & Register a Rule

Put your plugin JAR on the classpath alongside `jmqx-app.jar`. Use `:` on Linux/macOS and `;` on Windows PowerShell:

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

Then create a SQL rule targeting your custom sink `type`:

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

:::tip[Starter Project with Unit Tests]
For a complete standalone Maven project demonstrating both `AuditLifecycleHook` (`BrokerLifecycleHook`) and `ConsoleAlertRuleSinkPlugin` (`RuleSinkPlugin`, type `"console-alert"`), see `examples/spi-plugin-demo` in the JMQX repository. Build it locally with `./mvnw -B -pl jmqx-spi -am -DskipTests install && ./mvnw -B -f examples/spi-plugin-demo/pom.xml package`.
:::

## Troubleshooting & Best Practices {#troubleshooting}

| Symptom | Likely Cause | Fix |
| --- | --- | --- |
| Unknown sink type falls back to `log` | Missing `META-INF/services/com.jmqx.spi.RuleSinkPlugin`, JAR omitted from `-cp`, or `type()` mismatch | Confirm the descriptor file is inside the packaged JAR (`jar tf my-jmqx-plugin.jar`), check `-cp` separator (`:` vs `;`), and look for `[RULE][SPI]` warnings in startup logs. |
| `ServiceConfigurationError` or `NoSuchMethodError` | Plugin shaded a different version of `jmqx-spi` | Set `<scope>provided</scope>` on `com.jmqx:jmqx-spi` so the broker's version is used at runtime. |
| Increased broker tail latency | Blocking I/O inside `BrokerLifecycleHook` | Never perform synchronous HTTP, JDBC, or disk calls inside lifecycle hooks; enqueue to a bounded background executor or implement `RuleSinkPlugin` instead. |
| `plugin returned null sink` warning | `RuleSinkPlugin.create(...)` returned `null` | Validate config keys cleanly and throw a descriptive exception or return a valid `SpiRuleSink` instance. |

- **Related docs**: [SQL Rule Engine](./rule-engine.md), [Data Integration](./data-integration.md), [Configuration Reference](../best-practices/configuration-reference.md), and the [REST API Reference](/api).
