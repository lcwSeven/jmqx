# JMQX SPI Plugin Demo

Standalone example project demonstrating how to extend JMQX using the zero-dependency `jmqx-spi` contracts and `java.util.ServiceLoader`:

- `AuditLifecycleHook` (`BrokerLifecycleHook`): logs client connect, publish, and disconnect events.
- `ConsoleAlertRuleSinkPlugin` (`RuleSinkPlugin`): custom `"console-alert"` rule sink that logs matched rule events with a configurable `prefix`.

## 1. Install `jmqx-spi` Locally

From the repository root:

```bash
./mvnw -B -pl jmqx-spi -am -DskipTests install
```

## 2. Build & Test the Example Plugin

```bash
./mvnw -B -f examples/spi-plugin-demo/pom.xml package
```

## 3. Run JMQX with the Plugin on the Classpath

Package `jmqx-app.jar` (or extract a release archive) and launch with the plugin JAR included:

```bash
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -cp "jmqx-app/target/jmqx-app.jar:examples/spi-plugin-demo/target/jmqx-spi-plugin-demo-1.2.0.jar" \
  com.jmqx.JmqxApplication
```

On Windows PowerShell, replace `:` with `;` in `-cp`.

## 4. Register a Rule Using the Custom Sink

```bash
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

For full contract documentation, see [docs/SPI_GUIDE.md](../../docs/SPI_GUIDE.md).
