export const RULES_CHAPTERS = [
  {
    id: "rule-engine",
    group: "Data Integration & Extensions",
    title: "SQL Rule Engine Guide",
    breadcrumb: "Data Integration & Extensions / SQL Rule Engine",
    lead: "Use familiar SQL statements (SELECT ... FROM ... WHERE ...) to filter MQTT messages in real time, extract nested JSON fields, transform values, and route alerts or telemetry to downstream systems. Rules hot-reload without restarting nodes and automatically sync across every node in a cluster.",
    source: "SQL Rule Engine · /api/v2/rules · config/rules.yaml",
    html: `
<h2 id="re-syntax">SQL Syntax Structure</h2>
<p>Every rule has three parts: <code>SELECT</code> defines the fields to extract or transform, <code>FROM</code> specifies the MQTT topic filter to match (supports <code>+</code> and <code>#</code> wildcards inside double quotes), and an optional <code>WHERE</code> clause filters messages by condition.</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>SELECT
  clientid,
  topic,
  payload.temp AS temp,
  upper(coalesce(payload.unit, 'c')) AS unit,
  concat('alert:', clientid) AS tag
FROM "sensors/+/data"
WHERE payload.temp &gt; 80 AND regex_match(topic, '^sensors/room')</code></pre>
</div>
<p>To forward the full message context, use <code>SELECT * FROM "sensors/#"</code>. When a rule does not reference any <code>payload.*</code> field or <code>*</code>, JSON parsing is skipped automatically to reduce message processing overhead.</p>

<h2 id="re-context">Built-in Event Context Fields</h2>
<p>Reference the following fields directly in <code>SELECT</code> and <code>WHERE</code> clauses. For JSON payloads, use dot notation to reach nested objects and array items (for example, <code>payload.metrics.cpu</code> or <code>payload.readings.0</code>).</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Field</th><th>Type</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>clientid</code></td><td>String</td><td>Client ID that published the message</td></tr>
      <tr><td><code>username</code></td><td>String</td><td>Username of the publishing client</td></tr>
      <tr><td><code>topic</code></td><td>String</td><td>Actual publish topic name</td></tr>
      <tr><td><code>payload</code></td><td>JSON / String</td><td>Message payload; parsed as JSON only when JSON subfields or <code>*</code> are referenced, otherwise kept as a string</td></tr>
      <tr><td><code>payload.a.b</code></td><td>Any</td><td>Dot-notation access for nested JSON fields and array indices</td></tr>
      <tr><td><code>qos</code></td><td>Number</td><td>Message QoS level (0 / 1 / 2)</td></tr>
      <tr><td><code>retain</code></td><td>Boolean</td><td>Retain flag</td></tr>
      <tr><td><code>timestamp</code></td><td>Long</td><td>Broker receive timestamp (milliseconds)</td></tr>
      <tr><td><code>user_properties</code></td><td>Map</td><td>MQTT 5.0 <code>User Properties</code> (read individual entries via <code>user_properties.key</code> or <code>headers.key</code>)</td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-functions">All 10 Built-in SQL Functions</h2>
<p>Built-in functions can be used in both <code>SELECT</code> projections and <code>WHERE</code> conditions:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Function Signature</th><th>Description</th><th>Example</th></tr></thead>
    <tbody>
      <tr><td><code>upper(s)</code></td><td>Convert to uppercase</td><td><code>upper('ok')</code> → <code>"OK"</code></td></tr>
      <tr><td><code>lower(s)</code></td><td>Convert to lowercase</td><td><code>lower('HIGH')</code> → <code>"high"</code></td></tr>
      <tr><td><code>trim(s)</code></td><td>Trim leading and trailing whitespace</td><td><code>trim(' hi ')</code> → <code>"hi"</code></td></tr>
      <tr><td><code>strlen(s)</code></td><td>Return string length</td><td><code>strlen(payload.sn) &gt;= 8</code></td></tr>
      <tr><td><code>coalesce(a, b, ...)</code></td><td>Return the first non-null value</td><td><code>coalesce(payload.id, clientid)</code></td></tr>
      <tr><td><code>abs(n)</code></td><td>Return numeric absolute value</td><td><code>abs(payload.offset) &gt; 3</code></td></tr>
      <tr><td><code>round(n)</code></td><td>Round to the nearest integer</td><td><code>round(payload.temp)</code></td></tr>
      <tr><td><code>concat(a, b, ...)</code></td><td>Concatenate multiple arguments into a string</td><td><code>concat(clientid, ':', topic)</code></td></tr>
      <tr><td><code>regex_match(s, pattern)</code></td><td>Regular expression match</td><td><code>regex_match(topic, '^factory/')</code></td></tr>
      <tr><td><code>json_encode(obj)</code></td><td>Serialize an object to a JSON string</td><td><code>json_encode(payload)</code></td></tr>
    </tbody>
  </table>
</div>

<h3>Practical IoT Rule Examples</h3>
<p><strong>1. High-temperature alert with normalized fields</strong>: match only room sensors reporting above 80 degrees and supply a default unit.</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>SELECT
  clientid,
  topic,
  round(payload.temp) AS temp_c,
  upper(coalesce(payload.unit, 'c')) AS unit,
  timestamp
FROM "sensors/+/telemetry"
WHERE payload.temp &gt; 80 AND regex_match(topic, '^sensors/room-')</code></pre>
</div>
<p><strong>2. Low-battery warning with fallback identifier</strong>: fall back to <code>clientid</code> when <code>device_id</code> is omitted, ready for insertion into an alerts table.</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>SELECT
  coalesce(payload.device_id, clientid) AS device_id,
  payload.battery AS battery,
  json_encode(payload) AS raw_payload
FROM "devices/#"
WHERE payload.battery &lt; 20</code></pre>
</div>
<p><strong>3. Factory error event routing</strong>: validate serial number length and normalize status strings before routing events to a Kafka topic.</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>SELECT
  clientid,
  lower(trim(payload.status)) AS status,
  payload.error_code AS error_code,
  concat(clientid, ':', payload.error_code) AS event_key
FROM "factory/+/events"
WHERE strlen(payload.sn) &gt;= 8 AND lower(payload.status) = 'error'</code></pre>
</div>

<h2 id="re-lifecycle">Managing Rules, <code>rules.yaml</code> &amp; Cluster Hot-Sync</h2>
<p>JMQX supports three ways to manage rules. Every change takes effect <strong>without restarting the broker</strong> and automatically replicates across all nodes in a cluster:</p>
<ul>
  <li><strong>Web Console</strong>: create, edit, enable/disable, and delete rules from the "SQL Rule Engine" page, and monitor delivery counters for each rule and sink.</li>
  <li><strong>REST API v2</strong>: integrate rule automation into CI/CD or operations tools using <code>GET /api/v2/rules</code>, <code>POST /api/v2/rules</code>, and <code>DELETE /api/v2/rules/{id}</code>. SQL syntax is validated before saving; invalid SQL immediately returns HTTP <code>400</code> and is never activated.</li>
  <li><strong>Declarative file (<code>config/rules.yaml</code>)</strong>: keep baseline rules in version control. In addition to <code>config/rules.yaml</code> on the classpath, you can point to an external file with <code>-Djmqx.rules.file=/path/to/rules.yaml</code>.</li>
</ul>
<p><strong>Precedence</strong>: rules created or updated through the Web Console or REST API persist and take highest priority. On startup, <code>rules.yaml</code> only registers rule IDs that do not already exist, so restarts never overwrite live changes.</p>

<h3>Create or Update Rules via REST API</h3>
<div class="code-block">
  <div class="code-head"><span>Shell</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \\
  -H "Content-Type: application/json" \\
  -d '{
    "id": "high_temp_alert",
    "sql": "SELECT clientid, topic, payload.temp AS temp FROM \\"sensors/+/data\\" WHERE payload.temp &gt; 80",
    "enabled": true,
    "sinks": [
      {
        "id": "s1",
        "type": "republish",
        "topic": "alerts/\${clientid}",
        "qos": 1,
        "retain": false
      }
    ]
  }'</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>Shell</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># List all rules and delivery metrics
curl -u admin:"$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/rules

# Delete a rule (automatically synced across the cluster)
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/rules/high_temp_alert</code></pre>
</div>

<h3>Declare Rules in <code>config/rules.yaml</code></h3>
<div class="code-block">
  <div class="code-head"><span>config/rules.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  rules:
    enabled: true
    definitions:
      - id: high_temp_alert
        sql: SELECT clientid, topic, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp &gt; 80
        enabled: true
        sinks:
          - id: s1
            type: republish
            topic: alerts/\${clientid}
            qos: 1
            retain: false</code></pre>
</div>
`
  },
  {
    id: "data-sinks",
    group: "Data Integration & Extensions",
    title: "Data Integration Sinks & Message Bridging",
    breadcrumb: "Data Integration & Extensions / Data Integration Sinks & Message Bridging",
    lead: "Matched rule outputs are placed in an isolated buffer per sink and sent asynchronously in batches. Even if an external database, Kafka cluster, or HTTP webhook slows down or experiences a brief outage, live MQTT messaging continues unaffected.",
    source: "Data Integration Sinks · /api/v2/rules · config/bridge.yaml",
    html: `
<h2 id="sink-arch">Asynchronous Buffering &amp; Batch Delivery</h2>
<p>Each rule sink runs independently. A single rule can fan out to multiple sinks (for example, both Kafka and an HTTP webhook), and a slow downstream target only affects its own buffer without slowing down other sinks or MQTT publishers.</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Default Parameter</th><th>Value</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>queueCapacity</code></td><td><code>8192</code></td><td>Independent buffer size per sink; when full, new events are dropped without blocking MQTT traffic and counted in <code>dropped</code></td></tr>
      <tr><td><code>maxBatchSize</code></td><td><code>128</code></td><td>Maximum number of records sent per asynchronous batch</td></tr>
      <tr><td><code>maxLingerMs</code></td><td><code>50 ms</code></td><td>Maximum wait time before flushing a partial batch</td></tr>
      <tr><td><code>maxRetries</code></td><td><code>2</code></td><td>Retry attempts with backoff (20ms, 40ms...); records still failing after retries are counted in <code>deadLetter</code></td></tr>
    </tbody>
  </table>
</div>
<p>Use <code>GET /api/v2/rules</code> or the Web Console to monitor per-sink counters: <code>delivered</code> (successfully sent), <code>dropped</code> (skipped because the buffer was full), and <code>deadLetter</code> (failed after all retries).</p>

<h2 id="sink-republish">1. Republish (Back to an MQTT Topic)</h2>
<p>Republishes matched rule output to another MQTT topic on the broker, useful for alert fan-out or topic normalization. The target topic supports <code>\${topic}</code>, <code>\${clientid}</code>, <code>\${ruleid}</code>, and any SQL <code>SELECT</code> output field. Built-in loop protection prevents republished messages from triggering an infinite rule cycle.</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_repub",
  "type": "republish",
  "topic": "alerts/\${clientid}",
  "qos": 1,
  "retain": false
}</code></pre>
</div>

<h2 id="sink-kafka">2. Kafka</h2>
<p>Streams matched rule outputs as JSON strings to a Kafka topic in batches. Target topics support <code>\${topic}</code>, <code>\${clientid}</code>, <code>\${ruleid}</code>, and SQL output field templates. Use <code>keyField</code> to pick the partition key (defaults to <code>clientid</code> to keep messages from the same device ordered). Each batch awaits broker acknowledgment (10-second timeout) and retries on transient errors.</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_kafka",
  "type": "kafka",
  "bootstrapServers": "127.0.0.1:9092",
  "topic": "iot-alerts-\${clientid}",
  "keyField": "clientid",
  "acks": "1",
  "compressionType": "lz4"
}</code></pre>
</div>
<p>Common tuning options: <code>acks</code> defaults to <code>"1"</code> (set to <code>"all"</code> for stronger durability), and <code>compressionType</code> defaults to <code>"lz4"</code> for high-throughput IoT telemetry.</p>

<h2 id="sink-jdbc">3. JDBC Batch Insert (MySQL / PostgreSQL)</h2>
<p>Executes parameterized <code>INSERT</code> statements in transactional batches using a managed connection pool, automatically rolling back and retrying failed batches. <code>paramFields</code> binds each <code>?</code> placeholder in order and accepts <code>clientid</code>, <code>topic</code>, <code>ruleid</code>, any SQL output field, or the special <code>_json</code> value to store the entire rule output as a JSON string.</p>
<p><strong>MySQL Example:</strong></p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_mysql",
  "type": "jdbc",
  "jdbcUrl": "jdbc:mysql://127.0.0.1:3306/jmqx",
  "username": "root",
  "password": "",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}</code></pre>
</div>
<p><strong>PostgreSQL Example:</strong></p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_pg",
  "type": "jdbc",
  "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/jmqx",
  "username": "postgres",
  "password": "your-password",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}</code></pre>
</div>

<h2 id="sink-webhook">4. HTTP Webhook &amp; 5. Log</h2>
<p><strong>HTTP Webhook</strong> asynchronously sends each batch of matched events as a JSON array via HTTP <code>POST</code> over pooled connections, with configurable timeouts and custom headers. Non-2xx responses and network timeouts trigger automatic retries.</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_hook",
  "type": "webhook",
  "url": "http://127.0.0.1:9000/hook",
  "timeoutMs": 3000,
  "headers": {
    "Authorization": "Bearer your-token"
  }
}</code></pre>
</div>
<p><strong>Log Sink</strong> (<code>type: "log"</code>) writes matched events directly to the broker logs, making it ideal for validating SQL rules and inspecting extracted fields before connecting external targets:</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "id": "s_log",
  "type": "log"
}</code></pre>
</div>

<h2 id="sink-spi">Custom SPI Extensions (<code>jmqx-spi</code>)</h2>
<p>Beyond the built-in targets, you can plug in custom <code>BrokerLifecycleHook</code>, <code>MessageBridgePlugin</code>, and <code>RuleSinkPlugin</code> implementations via the zero-dependency <code>jmqx-spi</code> module and <code>ServiceLoader</code>. Custom rule sinks are automatically wrapped in the async micro-batch adapter with retry and dead-letter metrics. Read the full <a href="#spi-plugins">SPI Plugin Development guide →</a>, <a href="https://github.com/lcwSeven/jmqx/blob/master/docs/SPI_GUIDE.md" target="_blank" rel="noreferrer noopener">docs/SPI_GUIDE.md ↗</a>, or the runnable example in <a href="https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo" target="_blank" rel="noreferrer noopener">examples/spi-plugin-demo ↗</a>.</p>

<h2 id="sink-vs-bridge">Rule Engine Sinks vs. Legacy Message Bridge</h2>
<p>For new integrations, use SQL Rule Engine sinks:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Comparison</th><th>SQL Rule Engine Sink (Recommended)</th><th>Legacy Bridge (<code>config/bridge.yaml</code>)</th></tr></thead>
    <tbody>
      <tr><td>Filtering &amp; Transform</td><td>Full <code>SELECT / WHERE</code> + 10 built-in SQL functions</td><td>Topic filter only (raw passthrough)</td></tr>
      <tr><td>Hot Reload &amp; Cluster Sync</td><td>Web Console / REST API v2 hot reload with automatic cluster sync</td><td>Admin console config sync</td></tr>
      <tr><td>Supported Targets</td><td><code>republish / kafka / jdbc / webhook / log</code> + custom SPI sinks</td><td><code>kafka / rocketmq / mysql</code> + custom SPI bridges</td></tr>
      <tr><td>Isolation &amp; Metrics</td><td>Isolated buffers &amp; batch retries with <code>delivered / dropped / deadLetter</code></td><td>Shared global async delivery queue</td></tr>
    </tbody>
  </table>
</div>
`
  },
  {
    id: "spi-plugins",
    group: "Data Integration & Extensions",
    title: "SPI Plugin Development (jmqx-spi)",
    breadcrumb: "Data Integration & Extensions / SPI Plugins",
    lead: "Extend JMQX without modifying broker core modules. The zero-runtime-dependency jmqx-spi module exposes clean Java 25 contracts discovered automatically via ServiceLoader for lifecycle hooks, outbound bridges, and batched SQL rule sinks.",
    source: "docs/SPI_GUIDE.md",
    html: `
<h2 id="spi-overview">Design &amp; Guarantees</h2>
<ul>
  <li><strong>Zero runtime dependencies</strong>: plugin projects depend only on <code>com.jmqx:jmqx-spi</code> (<code>provided</code> scope).</li>
  <li><strong>Zero-allocation fast path</strong>: when no <code>BrokerLifecycleHook</code> is registered, event objects and payload copies are skipped entirely.</li>
  <li><strong>EventLoop isolation</strong>: hook exceptions are caught and logged per hook so one faulty plugin cannot disrupt broker traffic.</li>
  <li><strong>Async micro-batching for rule sinks</strong>: custom <code>RuleSinkPlugin</code> implementations are automatically wrapped in <code>SpiRuleSinkAdapter</code> (bounded queue, virtual-thread consumer, batching, retry, and dead-letter metrics).</li>
</ul>

<h2 id="spi-dependency">1. Add the Maven Dependency</h2>
<div class="code-block">
  <div class="code-head"><span>pom.xml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>&lt;dependency&gt;
    &lt;groupId&gt;com.jmqx&lt;/groupId&gt;
    &lt;artifactId&gt;jmqx-spi&lt;/artifactId&gt;
    &lt;version&gt;1.2.0&lt;/version&gt;
    &lt;scope&gt;provided&lt;/scope&gt;
&lt;/dependency&gt;</code></pre>
</div>

<h2 id="spi-contracts">2. Extension Points &amp; Record Payloads</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>SPI Interface</th><th>ServiceLoader Descriptor</th><th>Key Methods</th></tr></thead>
    <tbody>
      <tr><td><code>BrokerLifecycleHook</code></td><td><code>META-INF/services/com.jmqx.spi.BrokerLifecycleHook</code></td><td><code>name()</code>, <code>order()</code>, <code>onClientConnected</code>, <code>onClientDisconnected</code>, <code>onMessagePublished</code>, <code>close()</code></td></tr>
      <tr><td><code>MessageBridgePlugin</code></td><td><code>META-INF/services/com.jmqx.spi.MessageBridgePlugin</code></td><td><code>type()</code>, <code>create(Map&lt;String, String&gt;)</code> → <code>SpiMessageBridge</code> (<code>publish</code>, <code>close</code>)</td></tr>
      <tr><td><code>RuleSinkPlugin</code></td><td><code>META-INF/services/com.jmqx.spi.RuleSinkPlugin</code></td><td><code>type()</code>, <code>create(String sinkId, Map&lt;String, Object&gt; config)</code> → <code>SpiRuleSink</code> (<code>id</code>, <code>type</code>, <code>writeBatch</code>, <code>close</code>)</td></tr>
    </tbody>
  </table>
</div>

<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Immutable Record</th><th>Fields</th></tr></thead>
    <tbody>
      <tr><td><code>ClientConnectedEvent</code></td><td><code>clientId</code>, <code>username</code>, <code>clientIp</code>, <code>connectionType</code>, <code>protocolVersion</code>, <code>cleanStart</code>, <code>keepAliveSeconds</code>, <code>connectedAtMs</code></td></tr>
      <tr><td><code>ClientDisconnectedEvent</code></td><td><code>clientId</code>, <code>username</code>, <code>clientIp</code>, <code>connectionType</code>, <code>graceful</code>, <code>cleanStart</code>, <code>disconnectedAtMs</code></td></tr>
      <tr><td><code>MessagePublishedEvent</code></td><td><code>clientId</code>, <code>username</code>, <code>topic</code>, <code>byte[] payload</code> (defensive copy), <code>qos</code>, <code>retain</code>, <code>publishedAtMs</code></td></tr>
      <tr><td><code>SpiBridgeMessage</code></td><td><code>clientId</code>, <code>topic</code>, <code>byte[] payload</code> (defensive copy), <code>qos</code>, <code>retain</code>, <code>publishedAtMs</code></td></tr>
      <tr><td><code>SpiRuleActionEvent</code></td><td><code>ruleId</code>, <code>sourceTopic</code>, <code>clientId</code>, <code>Map&lt;String, Object&gt; data</code>, <code>matchedAtMs</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="spi-example">3. Implement a Lifecycle Hook &amp; Rule Sink</h2>
<p>Excerpted from the runnable <a href="https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo" target="_blank" rel="noreferrer noopener">examples/spi-plugin-demo ↗</a> project:</p>
<div class="code-block">
  <div class="code-head"><span>AuditLifecycleHook.java</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>package com.jmqx.examples.spi;

import com.jmqx.spi.*;
import java.util.logging.Logger;

public final class AuditLifecycleHook implements BrokerLifecycleHook {
    private static final Logger LOG = Logger.getLogger(AuditLifecycleHook.class.getName());

    @Override public String name() { return "audit-lifecycle-hook"; }
    @Override public int order() { return 10; }

    @Override
    public void onClientConnected(ClientConnectedEvent event) {
        LOG.info(() -&gt; "[AUDIT] connected clientId=" + event.clientId()
            + ", protocol=" + event.protocolVersion());
    }
}</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>ConsoleAlertRuleSinkPlugin.java</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>package com.jmqx.examples.spi;

import com.jmqx.spi.*;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class ConsoleAlertRuleSinkPlugin implements RuleSinkPlugin {
    private static final Logger LOG = Logger.getLogger(ConsoleAlertRuleSinkPlugin.class.getName());

    @Override public String type() { return "console-alert"; }

    @Override
    public SpiRuleSink create(String sinkId, Map&lt;String, Object&gt; config) {
        String prefix = String.valueOf(config.getOrDefault("prefix", "[ALERT]"));
        return new SpiRuleSink() {
            @Override public String id() { return sinkId; }
            @Override public String type() { return "console-alert"; }
            @Override public void writeBatch(List&lt;SpiRuleActionEvent&gt; batch) {
                for (SpiRuleActionEvent event : batch) {
                    LOG.info(() -&gt; prefix + " rule=" + event.ruleId() + " data=" + event.data());
                }
            }
        };
    }
}</code></pre>
</div>
<p>Register both implementations under <code>src/main/resources/META-INF/services/</code>:</p>
<div class="code-block">
  <div class="code-head"><span>META-INF/services/com.jmqx.spi.RuleSinkPlugin</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>com.jmqx.examples.spi.ConsoleAlertRuleSinkPlugin</code></pre>
</div>

<h2 id="spi-run">4. Build, Launch &amp; Register a Rule</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Install jmqx-spi and build the demo plugin
./mvnw -B -pl jmqx-spi -am -DskipTests install
./mvnw -B -f examples/spi-plugin-demo/pom.xml package

# 2. Launch JMQX with the plugin JAR on the classpath (use ';' on Windows)
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -cp "jmqx-app/target/jmqx-app.jar:examples/spi-plugin-demo/target/jmqx-spi-plugin-demo-1.2.0.jar" \\
  com.jmqx.JmqxApplication

# 3. Create a SQL rule targeting the custom sink
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/rules \\
  -H 'Content-Type: application/json' \\
  -d '{
    "id": "demo_alert",
    "sql": "SELECT payload.temp AS temp, clientid FROM \\"sensors/+/data\\" WHERE payload.temp &gt; 30",
    "enabled": true,
    "sinks": [
      { "id": "s1", "type": "console-alert", "prefix": "[HIGH-TEMP]" }
    ]
  }'</code></pre>
</div>
<div class="callout note">
  <strong class="callout-title">Threading Tip</strong>
  <p><code>BrokerLifecycleHook</code> callbacks execute synchronously on the broker thread — offload blocking database or HTTP calls to your own executor. Custom <code>RuleSinkPlugin</code> sinks already run asynchronously on a virtual thread inside <code>SpiRuleSinkAdapter</code>.</p>
</div>
`
  }
];
