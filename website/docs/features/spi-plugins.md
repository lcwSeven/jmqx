---
sidebar_position: 5
title: "SPI Plugin Development (jmqx-spi)"
description: "Extend JMQX without modifying broker core modules. The zero-runtime-dependency jmqx-spi module exposes clean Java 25 contracts discovered automatically via ServiceLoader for lifecycle hooks, outbound bridges, and batched SQL rule sinks."
---

Extend JMQX without modifying broker core modules. The zero-runtime-dependency jmqx-spi module exposes clean Java 25 contracts discovered automatically via ServiceLoader for lifecycle hooks, outbound bridges, and batched SQL rule sinks.

## Design & Guarantees {#spi-overview}

- **Zero runtime dependencies**: plugin projects depend only on `com.jmqx:jmqx-spi` (`provided` scope).
- **Zero-allocation fast path**: when no `BrokerLifecycleHook` is registered, event objects and payload copies are skipped entirely.
- **EventLoop isolation**: hook exceptions are caught and logged per hook so one faulty plugin cannot disrupt broker traffic.
- **Async micro-batching for rule sinks**: custom `RuleSinkPlugin` implementations are automatically wrapped in `SpiRuleSinkAdapter` (bounded queue, virtual-thread consumer, batching, retry, and dead-letter metrics).

## 1. Add the Maven Dependency {#spi-dependency}

```xml title="pom.xml"
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## 2. Extension Points & Record Payloads {#spi-contracts}

| SPI Interface | ServiceLoader Descriptor | Key Methods |
| --- | --- | --- |
| `BrokerLifecycleHook` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | `name()`, `order()`, `onClientConnected`, `onClientDisconnected`, `onMessagePublished`, `close()` |
| `MessageBridgePlugin` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | `type()`, `create(Map)` → `SpiMessageBridge` (`publish`, `close`) |
| `RuleSinkPlugin` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | `type()`, `create(String sinkId, Map config)` → `SpiRuleSink` (`id`, `type`, `writeBatch`, `close`) |

| Immutable Record | Fields |
| --- | --- |
| `ClientConnectedEvent` | `clientId`, `username`, `clientIp`, `connectionType`, `protocolVersion`, `cleanStart`, `keepAliveSeconds`, `connectedAtMs` |
| `ClientDisconnectedEvent` | `clientId`, `username`, `clientIp`, `connectionType`, `graceful`, `cleanStart`, `disconnectedAtMs` |
| `MessagePublishedEvent` | `clientId`, `username`, `topic`, `byte[] payload` (defensive copy), `qos`, `retain`, `publishedAtMs` |
| `SpiBridgeMessage` | `clientId`, `topic`, `byte[] payload` (defensive copy), `qos`, `retain`, `publishedAtMs` |
| `SpiRuleActionEvent` | `ruleId`, `sourceTopic`, `clientId`, `Map data`, `matchedAtMs` |

## 3. Implement a Lifecycle Hook & Rule Sink {#spi-example}

Excerpted from the runnable [examples/spi-plugin-demo ↗](https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo) project:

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

Register both implementations under `src/main/resources/META-INF/services/`:

```bash title="META-INF/services/com.jmqx.spi.RuleSinkPlugin"
com.jmqx.examples.spi.ConsoleAlertRuleSinkPlugin
```

## 4. Build, Launch & Register a Rule {#spi-run}

```bash
# 1. Install jmqx-spi and build the demo plugin
./mvnw -B -pl jmqx-spi -am -DskipTests install
./mvnw -B -f examples/spi-plugin-demo/pom.xml package

# 2. Launch JMQX with the plugin JAR on the classpath (use ';' on Windows)
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app/target/jmqx-app.jar:examples/spi-plugin-demo/target/jmqx-spi-plugin-demo-1.2.0.jar" \
  com.jmqx.JmqxApplication

# 3. Create a SQL rule targeting the custom sink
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

:::note[Threading Tip]
`BrokerLifecycleHook` callbacks execute synchronously on the broker thread — offload blocking database or HTTP calls to your own executor. Custom `RuleSinkPlugin` sinks already run asynchronously on a virtual thread inside `SpiRuleSinkAdapter`.
:::
