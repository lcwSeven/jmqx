export const RULES_CHAPTERS = [
  {
    id: "rule-engine",
    group: "Data Integration & Rule Engine",
    title: "Complete Guide to the SQL Rule Engine",
    breadcrumb: "Data Integration & Rule Engine / SQL Rule Engine",
    lead: "The standalone jmqx-rule module implements an EMQX-style SQL rule engine: recursive-descent parsing compiles rules into a reflection-free AST, the hot path performs lock-free matching against an immutable index snapshot, and rules hot-sync across the cluster via Multi-Raft admin.rules while persisting in cf_admin.",
    source: "jmqx-rule/src/main/java/com/jmqx/rule/RuleEngine.java",
    html: `
<h2 id="re-syntax">SQL Syntax Structure</h2>
<p>Each rule consists of a <code>SELECT</code> projection, a <code>FROM</code> topic filter, and an optional <code>WHERE</code> filter condition:</p>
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

<h2 id="re-context">Built-in Event Context Fields</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Field</th><th>Type</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>clientid</code></td><td>String</td><td>Client ID that published the message</td></tr>
      <tr><td><code>username</code></td><td>String</td><td>Username of the publishing client</td></tr>
      <tr><td><code>topic</code></td><td>String</td><td>Actual publish topic name</td></tr>
      <tr><td><code>payload</code></td><td>JSON / String</td><td>Message payload (lazy Jackson parsing; skipped if no JSON field is referenced)</td></tr>
      <tr><td><code>payload.a.b</code></td><td>Any</td><td>Dot-notation access for nested JSON fields</td></tr>
      <tr><td><code>qos</code></td><td>Number</td><td>Message QoS (0 / 1 / 2)</td></tr>
      <tr><td><code>retain</code></td><td>Boolean</td><td>Retain flag</td></tr>
      <tr><td><code>timestamp</code></td><td>Long</td><td>Broker receive timestamp (milliseconds)</td></tr>
      <tr><td><code>user_properties</code></td><td>Map</td><td>MQTT 5.0 <code>User Properties</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-functions">All 10 Built-in SQL Functions</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Function Signature</th><th>Description</th><th>Example</th></tr></thead>
    <tbody>
      <tr><td><code>upper(s)</code></td><td>Convert to uppercase</td><td><code>upper('ok')</code> → <code>"OK"</code></td></tr>
      <tr><td><code>lower(s)</code></td><td>Convert to lowercase</td><td><code>lower('HIGH')</code> → <code>"high"</code></td></tr>
      <tr><td><code>trim(s)</code></td><td>Trim leading and trailing whitespace</td><td><code>trim(' hi ')</code> → <code>"hi"</code></td></tr>
      <tr><td><code>strlen(s)</code></td><td>String length</td><td><code>strlen(payload.sn) &gt;= 8</code></td></tr>
      <tr><td><code>coalesce(a, b, ...)</code></td><td>Return the first non-null value</td><td><code>coalesce(payload.id, clientid)</code></td></tr>
      <tr><td><code>abs(n)</code></td><td>Numeric absolute value</td><td><code>abs(payload.offset) &gt; 3</code></td></tr>
      <tr><td><code>round(n)</code></td><td>Round to nearest integer</td><td><code>round(payload.temp)</code></td></tr>
      <tr><td><code>concat(a, b, ...)</code></td><td>Concatenate multiple arguments into a string</td><td><code>concat(clientid, ':', topic)</code></td></tr>
      <tr><td><code>regex_match(s, pattern)</code></td><td>Regular expression match</td><td><code>regex_match(topic, '^factory/')</code></td></tr>
      <tr><td><code>json_encode(obj)</code></td><td>Serialize an object to a JSON string</td><td><code>json_encode(payload)</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-lifecycle">Declarative <code>rules.yaml</code> &amp; Cluster Hot-Sync Precedence</h2>
<p>JMQX supports two ways to deploy rules, working together in the following priority order:</p>
<ol>
  <li><strong>RocksDB-persisted rules (<code>cf_admin</code>, highest priority)</strong>: Rules created or updated via <code>POST /api/v2/rules</code> or the console's "SQL Rule Engine" page are first validated by <code>RuleSqlParser.parse(sql)</code> (invalid SQL immediately returns HTTP <code>400</code> and <strong>never</strong> allocates orphan sink threads), then replicated cluster-wide through the Multi-Raft <code>admin.rules</code> namespace and persisted to <code>cf_admin</code>.</li>
  <li><strong>Declarative <code>config/rules.yaml</code> and <code>-Djmqx.rules.file</code></strong>: Loaded at startup via <code>DeclarativeRuleLoader</code>; only rule IDs not already present in <code>cf_admin</code> are registered so restarts never overwrite live hot updates.</li>
</ol>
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
    group: "Data Integration & Rule Engine",
    title: "Data Integration Sinks & Message Bridging",
    breadcrumb: "Data Integration & Rule Engine / Sinks & Bridge",
    lead: "Every rule sink extends AbstractBatchedRuleSink with an isolated bounded blocking queue and a virtual-thread micro-batch consumer, ensuring slow downstream targets never back-pressure or block the MQTT message forwarding hot path.",
    source: "jmqx-rule/src/main/java/com/jmqx/rule/sink/AbstractBatchedRuleSink.java",
    html: `
<h2 id="sink-arch">Isolated Micro-Batch Sink Execution Model</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Default Parameter</th><th>Value</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>queueCapacity</code></td><td><code>8192</code></td><td>Dedicated bounded queue per sink; full queues drop non-blockingly and increment <code>dropped</code></td></tr>
      <tr><td><code>maxBatchSize</code></td><td><code>128</code></td><td>Maximum records per <code>writeBatch</code> call</td></tr>
      <tr><td><code>maxLingerMs</code></td><td><code>50 ms</code></td><td>Maximum wait window to accumulate a batch</td></tr>
      <tr><td><code>maxRetries</code></td><td><code>2</code></td><td>Exponential backoff retry count (20ms, 40ms...); exhausted records increment <code>deadLetter</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="sink-republish">1. Republish (Back to Broker)</h2>
<p>Supports template variables including <code>\${topic}</code>, <code>\${clientid}</code>, <code>\${ruleid}</code>, and any SQL output field. Internally tagged with source identifier <code>$rule</code> to prevent infinite republish loops.</p>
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

<h2 id="sink-kafka">2. Kafka (<code>KafkaBatchedRuleSink</code>)</h2>
<p>Backed by <code>KafkaProducer&lt;String, String&gt;</code> (defaults: <code>linger.ms=10</code>, <code>batch.size=65536</code>, <code>lz4</code> compression). Each batch calls <code>flush()</code> and awaits broker acknowledgment (10s timeout), triggering backoff retries on failure.</p>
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

<h2 id="sink-jdbc">3. JDBC Batch Insert (<code>JdbcBatchedRuleSink</code>)</h2>
<p>Uses a HikariCP connection pool with transactional <code>PreparedStatement.addBatch() / executeBatch()</code> processing, automatically rolling back and retrying on failure. The special parameter name <code>_json</code> serializes the entire projected rule result as a JSON string.</p>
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

<h2 id="sink-webhook">4. Webhook &amp; 5. Log</h2>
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
<p><code>type: "log"</code> writes matched events directly to the log, which is convenient for rule debugging and integration testing.</p>

<h2 id="sink-vs-bridge">Rule Engine Sinks vs. Legacy Message Bridge</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Comparison</th><th>SQL Rule Engine Sink (Recommended)</th><th>Legacy Bridge (<code>config/bridge.yaml</code>)</th></tr></thead>
    <tbody>
      <tr><td>Filtering &amp; Transform</td><td>Full <code>SELECT / WHERE</code> + 10 SQL functions</td><td>Topic filter only (raw passthrough)</td></tr>
      <tr><td>Hot Reload</td><td>REST API v2 / Console hot publish + Multi-Raft sync</td><td>Admin console config sync</td></tr>
      <tr><td>Supported Targets</td><td><code>republish / kafka / jdbc / webhook / log</code></td><td><code>kafka / rocketmq / mysql</code></td></tr>
      <tr><td>Isolation &amp; Metrics</td><td>Isolated micro-batch queue, <code>delivered / dropped / deadLetter</code></td><td>Global async worker queue</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
