# JMQX SPI Extension Guide

The `jmqx-spi` module provides zero-runtime-dependency Java 25 contracts discovered via `java.util.ServiceLoader`. Teams can extend JMQX with lifecycle hooks, outbound message bridges, and batched SQL rule sinks without modifying broker core modules.

## Dependency

Add `jmqx-spi` with `provided` scope so your plugin JAR stays lightweight and uses the runtime contracts bundled inside `jmqx-app.jar`:

```xml
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## Extension Points

| SPI Interface | Package | ServiceLoader File | Key Methods | Purpose |
| :--- | :--- | :--- | :--- | :--- |
| `BrokerLifecycleHook` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | `name()`, `order()`, `onClientConnected(...)`, `onClientDisconnected(...)`, `onMessagePublished(...)`, `close()` | Observe connect, publish, and disconnect lifecycle events |
| `MessageBridgePlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | `type()`, `create(Map<String, String>)` → `SpiMessageBridge` (`publish`, `close`) | Add custom outbound message bridges referenced by `jmqx.bridge.types` |
| `RuleSinkPlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | `type()`, `create(String sinkId, Map<String, Object> config)` → `SpiRuleSink` (`id`, `type`, `writeBatch`, `close`) | Add custom batched sinks referenced in SQL rule definitions |

## Event & Message Records

All SPI payloads are immutable Java 25 `record` types (`byte[]` payloads are defensively copied so plugins cannot mutate shared broker state):

| Record | Fields |
| :--- | :--- |
| `ClientConnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `String protocolVersion`, `boolean cleanStart`, `int keepAliveSeconds`, `long connectedAtMs` |
| `ClientDisconnectedEvent` | `String clientId`, `String username`, `String clientIp`, `String connectionType`, `boolean graceful`, `boolean cleanStart`, `long disconnectedAtMs` |
| `MessagePublishedEvent` | `String clientId`, `String username`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` |
| `SpiBridgeMessage` | `String clientId`, `String topic`, `byte[] payload`, `int qos`, `boolean retain`, `long publishedAtMs` |
| `SpiRuleActionEvent` | `String ruleId`, `String sourceTopic`, `String clientId`, `Map<String, Object> data`, `long matchedAtMs` |

## Lifecycle Hooks

Implement `BrokerLifecycleHook` and register the fully qualified class name in `META-INF/services/com.jmqx.spi.BrokerLifecycleHook`. Hooks execute in ascending `order()` priority (default `0`). Exceptions thrown inside a hook are caught and logged so broker EventLoops remain isolated.

- When no hooks are registered, the hot path skips event object construction and payload copying entirely (zero allocation).
- Hooks run on the broker thread; offload blocking I/O to your own executor.

## Custom Message Bridges

Implement `MessageBridgePlugin`, returning a unique case-insensitive `type()` and a `SpiMessageBridge` instance from `create(Map<String, String> properties)`. Configure topic filters using `<type>.sourceTopicFilters` or the global bridge `topicFilters` setting, and include your `<type>` in `jmqx.bridge.types`.

## Custom Rule Sinks

Implement `RuleSinkPlugin`, returning a unique case-insensitive `type()` and a `SpiRuleSink` instance from `create(String sinkId, Map<String, Object> config)`. JMQX automatically wraps custom sinks inside `SpiRuleSinkAdapter` (bounded queue, virtual-thread consumer, micro-batching, and retry/dead-letter metrics).

```java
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

Register the implementation in `src/main/resources/META-INF/services/com.jmqx.spi.RuleSinkPlugin`:

```text
com.example.jmqx.WebhookBatchPlugin
```

## Packaging, Launch & Rule Registration

Place your plugin JAR on the JMQX classpath alongside `jmqx-app.jar`, ensuring `META-INF/services/` descriptor files are included:

```bash
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app.jar:my-jmqx-plugin.jar" \
  com.jmqx.JmqxApplication
```

On Windows PowerShell, use `;` instead of `:` in `-cp`. Then register a SQL rule targeting your custom sink:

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

For a complete runnable project with unit tests, see [examples/spi-plugin-demo](../examples/spi-plugin-demo/README.md).
