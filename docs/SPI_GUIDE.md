# JMQX SPI Extension Guide

The `jmqx-spi` module provides zero-dependency Java 25 contracts discovered via `java.util.ServiceLoader`. Teams can extend JMQX without modifying broker core modules.

## Dependency

```xml
<dependency>
    <groupId>com.jmqx</groupId>
    <artifactId>jmqx-spi</artifactId>
    <version>1.2.0</version>
    <scope>provided</scope>
</dependency>
```

## Available Extension Points

| SPI Interface | Package | Registration File | Purpose |
| :--- | :--- | :--- | :--- |
| `BrokerLifecycleHook` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.BrokerLifecycleHook` | Observe connect, publish, and disconnect lifecycle events |
| `MessageBridgePlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.MessageBridgePlugin` | Add custom outbound message bridges referenced by `jmqx.bridge.types` |
| `RuleSinkPlugin` | `com.jmqx.spi` | `META-INF/services/com.jmqx.spi.RuleSinkPlugin` | Add custom batched sinks referenced in SQL rule definitions |

## Lifecycle Hooks

Implement `BrokerLifecycleHook` and register the fully qualified class name in `META-INF/services/com.jmqx.spi.BrokerLifecycleHook`. Hooks execute in ascending `order()` priority. Exceptions thrown inside a hook are caught and logged so broker EventLoops remain isolated.

- When no hooks are registered, the hot path skips event object construction and payload copying entirely.
- Hooks run on the broker thread; offload blocking I/O to your own executor.

## Custom Message Bridges

Implement `MessageBridgePlugin`, returning a unique case-insensitive `type()` and a `SpiMessageBridge` instance from `create(Map<String, String> properties)`. Configure topic filters using `<type>.sourceTopicFilters` or the global bridge `topicFilters` setting.

## Custom Rule Sinks

Implement `RuleSinkPlugin`, returning a unique case-insensitive `type()` and a `SpiRuleSink` instance from `create(String sinkId, Map<String, Object> config)`. JMQX automatically wraps custom sinks inside `SpiRuleSinkAdapter` (bounded queue, virtual-thread consumer, micro-batching, and retry/dead-letter metrics).

## Packaging & Deployment

Place your plugin JAR on the JMQX classpath alongside `jmqx-app.jar`, ensuring `META-INF/services/` descriptor files are included:

```bash
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app.jar:my-jmqx-plugin.jar" \
  com.jmqx.JmqxApplication
```

See the runnable standalone example at [examples/spi-plugin-demo](../examples/spi-plugin-demo/README.md).
