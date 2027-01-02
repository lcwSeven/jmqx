export const PROTOCOL_CHAPTERS = [
  {
    id: "features",
    group: "MQTT Protocol & Core",
    title: "MQTT 3.1.1 & 5.0 Protocol Features",
    breadcrumb: "MQTT Protocol & Core / Protocol Features",
    lead: "JMQX is fully compatible with MQTT 3.1.1 and supports core MQTT 5.0 features—including reliable delivery, session recovery, flow control, topic aliases, subscription options, property pass-through, and will messages—so device and backend integration stays simple and predictable.",
    source: "jmqx-app/src/main/resources/config/broker.yaml",
    html: `
<h2 id="mqtt-matrix">Protocol Capability Matrix</h2>
<p>The table below summarizes the key protocol features available in JMQX from an application developer's perspective, including version differences and when to use each feature:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Feature</th><th>MQTT 3.1.1</th><th>MQTT 5.0</th><th>What It Does &amp; When to Use It</th></tr></thead>
    <tbody>
      <tr><td>QoS 0 / 1 / 2</td><td>✓</td><td>✓</td><td>Match reliability to your workload: QoS 0 for telemetry, QoS 1 for commands/state updates, QoS 2 for critical transactions. Cap the global limit with <code>jmqx.broker.maxQos</code> (default <code>2</code>)</td></tr>
      <tr><td>Clean Start &amp; Session Expiry</td><td>Clean Session</td><td>✓</td><td>Controls whether subscriptions and queued offline messages survive disconnects. MQTT 5.0 supports <code>0</code> (clear immediately), a finite number of seconds, or <code>0xFFFFFFFF</code> (never expire)</td></tr>
      <tr><td>Server-Assigned ClientId</td><td>—</td><td>✓</td><td>Generates a unique ID and returns it in <code>CONNACK</code> when a client connects with an empty <code>clientId</code>—handy for ephemeral subscribers and test tools</td></tr>
      <tr><td>Dynamic KeepAlive</td><td>✓</td><td>✓</td><td>Automatically monitors idle connections at 1.5x the negotiated keep-alive interval (rounded up), balancing battery savings with prompt offline detection</td></tr>
      <tr><td>Topic Alias</td><td>—</td><td>✓</td><td>Replaces repeated long topic names with short integer aliases (default limit: 64 per connection) to cut bandwidth on cellular or constrained links</td></tr>
      <tr><td>Receive Maximum</td><td>—</td><td>✓</td><td>Paces outbound QoS 1/2 deliveries to match each client's declared window; excess messages queue automatically and drain as acknowledgments arrive</td></tr>
      <tr><td>Maximum Packet Size</td><td>—</td><td>✓</td><td>Automatically skips outbound packets larger than the client's declared maximum, protecting memory-constrained embedded devices</td></tr>
      <tr><td>Will Delay Interval</td><td>—</td><td>✓</td><td>Delays publishing an offline alert during brief network blips; if the device reconnects before the delay expires, the will is cancelled</td></tr>
      <tr><td>Message Expiry Interval</td><td>—</td><td>✓</td><td>Attaches a TTL to offline and retained messages so reconnecting devices never act on stale commands or outdated readings</td></tr>
      <tr><td>Subscription Options (NL / RAP / RH / SubId)</td><td>—</td><td>✓</td><td>Fine-tune loopback prevention, <code>retain</code> flag forwarding, retained delivery on subscribe, and numeric subscription IDs for message dispatching</td></tr>
      <tr><td>Property Pass-Through</td><td>—</td><td>✓</td><td>Preserves <code>User Properties</code>, <code>Payload Format Indicator</code>, <code>Content Type</code>, <code>Response Topic</code>, and <code>Correlation Data</code> end-to-end for request/response flows and tracing</td></tr>
      <tr><td>DISCONNECT Reason Code</td><td>No will on disconnect</td><td>✓</td><td>Supports <code>0x04</code> (disconnect with will) to trigger will delivery intentionally; during planned node drain, JMQX sends <code>0x8B</code> (server shutting down) so clients reconnect elsewhere</td></tr>
    </tbody>
  </table>
</div>

<h2 id="mqtt-will">Will Messages &amp; Delayed Publishing</h2>
<p>Will messages make it easy to detect unexpected device disconnects. A client registers a will message (topic, payload, QoS, retain flag) during <code>CONNECT</code>, and the broker publishes it automatically if the connection drops abruptly. By default, <code>jmqx.will.persist.enabled=true</code> saves registered wills to built-in embedded local storage.</p>
<ul>
  <li><strong>Clean disconnect</strong>: Sending <code>DISCONNECT</code> in MQTT 3.1.1 or reason code <code>0x00</code> in MQTT 5.0 signals an intentional offline transition. JMQX discards the will record without publishing it.</li>
  <li><strong>Abnormal disconnect or <code>DISCONNECT(0x04)</code></strong>: When a <code>Will Delay Interval</code> is set, the effective delay is <code>min(Will Delay, Session Expiry)</code>. If the client reconnects inside that window, the pending will is cancelled immediately to avoid false alarms.</li>
  <li><strong>Payload size guard</strong>: Will payloads larger than <code>jmqx.broker.maxWillPayloadBytes</code> (default <code>1 MB</code>) are rejected during <code>CONNECT</code> so a single client cannot exhaust broker memory.</li>
</ul>
<div class="code-block">
  <div class="code-head"><span>bash (mosquitto_sub example: register a delayed will)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \\
  -D connect session-expiry-interval 300 \\
  --will-topic 'devices/gw-01/status' \\
  --will-payload '{"online":false}' \\
  --will-qos 1 --will-retain \\
  -D will will-delay-interval 30 \\
  -t 'devices/gw-01/cmd'</code></pre>
</div>

<h2 id="mqtt-subopts">MQTT 5.0 Subscription Options</h2>
<p>MQTT 5.0 clients can attach per-subscription options to control exactly how matching messages are delivered:</p>
<ul>
  <li><strong><code>No Local (NL=1)</code></strong>: Suppresses delivery when the publisher and subscriber use the same <code>clientId</code>, preventing feedback loops on bidirectional topics. The subscription option is always honoured; the broker-wide switch <code>jmqx.broker.publish.noLocalEnabled</code> (default <code>false</code>) additionally suppresses loopback for every client — that is not MQTT behaviour, enable it only if you relied on it.</li>
  <li><strong><code>Retain As Published (RAP=1)</code></strong>: Keeps the original <code>retain</code> flag when forwarding messages. When set to <code>0</code>, normal live deliveries force <code>retain=false</code> so subscribers can distinguish live updates from stored state.</li>
  <li><strong><code>Retain Handling (RH)</code></strong>: <code>0</code> = send matching retained messages on every <code>SUBSCRIBE</code>; <code>1</code> = send only when creating a new subscription; <code>2</code> = never send retained messages.</li>
  <li><strong><code>Subscription Identifier</code></strong>: Associates a numeric ID with the subscription (persisted with the session) and returns it on matching deliveries so clients can route payloads cleanly.</li>
</ul>

<div class="callout note">
  <strong class="callout-title">Safe Duplicate ClientId Takeover</strong>
  <p>MQTT allows only one active connection per <code>clientId</code>. When a device reconnects over a flaky network and replaces its previous socket, the late disconnect event from the old connection cannot accidentally clear the new connection's online session or subscriptions.</p>
</div>
`
  },
  {
    id: "routing-shared",
    group: "MQTT Protocol & Core",
    title: "Topics, Shared Subscriptions & Retained Messages",
    breadcrumb: "MQTT Protocol & Core / Topics, Shared Subscriptions & Retained",
    lead: "Learn how MQTT topics and wildcards work, distribute message load across backend consumers with shared subscriptions, and use retained messages so newly connected clients immediately see the latest state.",
    source: "jmqx-app/src/main/resources/config/retained.yaml",
    html: `
<h2 id="route-two-tier">Topic Structure &amp; Wildcards (<code>+</code>, <code>#</code>)</h2>
<p>MQTT topics are case-sensitive UTF-8 hierarchies separated by forward slashes (<code>/</code>). Publishers always send to exact topic names without wildcards, while subscribers can match multiple topics using <code>+</code> or <code>#</code>:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Wildcard</th><th>Meaning</th><th>Example Filter</th><th>Matching Behavior</th></tr></thead>
    <tbody>
      <tr><td>None (exact topic)</td><td>Matches only the exact topic name</td><td><code>factory/line1/temp</code></td><td>Matches <code>factory/line1/temp</code>; does not match <code>factory/line1/humidity</code></td></tr>
      <tr><td><code>+</code> (single-level)</td><td>Matches any <strong>single</strong> hierarchy level</td><td><code>factory/+/temp</code></td><td>Matches <code>factory/line1/temp</code> and <code>factory/line2/temp</code>; does not match <code>factory/line1/a/temp</code></td></tr>
      <tr><td><code>#</code> (multi-level)</td><td>Matches the current level and <strong>all</strong> sub-levels; must appear last</td><td><code>factory/line1/#</code></td><td>Matches <code>factory/line1</code>, <code>factory/line1/temp</code>, and <code>factory/line1/a/b</code></td></tr>
    </tbody>
  </table>
</div>
<p>Standard subscriptions use fan-out semantics: every matching subscriber receives its own copy of each published message. By default, each client may hold up to <code>1000</code> subscriptions (<code>jmqx.broker.maxSubscriptionsPerClient</code>).</p>

<h2 id="route-zerocopy">Practical Topic Design Tips</h2>
<p>A clean topic hierarchy keeps authorization simple and prevents routing bottlenecks as your fleet grows:</p>
<ul>
  <li><strong>Go from coarse to specific</strong>: Structure topics like <code>{tenant}/{region}/{deviceId}/{messageType}</code> (for example, <code>prod/east/gw-1024/telemetry</code>) so ACL rules and wildcard filters stay concise.</li>
  <li><strong>Avoid leading slashes</strong>: <code>/devices/01</code> creates an extra empty root level that is easy to confuse with <code>devices/01</code>.</li>
  <li><strong>Skip overly broad <code>#</code> subscriptions at high volume</strong>: Subscribe to narrow prefixes (such as <code>prod/east/+/telemetry</code>) instead of having a single consumer pull every message on <code>#</code>.</li>
  <li><strong>Separate uplink and downlink topics</strong>: Put device reports under <code>devices/{id}/state</code> and server commands under <code>devices/{id}/cmd</code> so you can apply distinct permissions and QoS levels.</li>
  <li><strong>Keep dynamic values out of topic names</strong>: Never embed timestamps or random request IDs inside topics; put them in the payload or MQTT 5.0 <code>User Properties</code> instead.</li>
</ul>

<h2 id="route-shared">Load Balancing with Shared Subscriptions (<code>$share/{group}/{topic}</code>)</h2>
<p>With standard subscriptions, running multiple copies of a backend service causes every instance to process duplicate messages. Shared subscriptions (<code>$share/{group}/{topicFilter}</code>) distribute matching messages across all members of a named group in round-robin order so each message goes to <strong>one</strong> consumer in the group.</p>
<ul>
  <li><strong>Independent groups</strong>: Separate groups such as <code>$share/db-writers/sensors/+/data</code> and <code>$share/alerts/sensors/+/data</code> each receive the full stream while load-balancing internally among their own workers.</li>
  <li><strong>Group size limit</strong>: Set <code>jmqx.shared.maxSubscribersPerGroup</code> (default <code>1000</code>) to cap the number of members in any single shared group.</li>
  <li><strong>Slow-consumer protection</strong>: If a consumer repeatedly becomes unwritable due to backpressure and hits <code>jmqx.shared.slowConsumerStrikeThreshold</code> (default <code>3</code>), it is automatically removed from active dispatch so it cannot stall the rest of the group.</li>
</ul>
<div class="code-block">
  <div class="code-head"><span>bash (run two backend workers in one shared group)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Worker A
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-a -t '$share/workers/sensors/+/data' -v

# Worker B
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-b -t '$share/workers/sensors/+/data' -v</code></pre>
</div>

<h2 id="route-retained">Retained Messages &amp; Capacity Limits</h2>
<p>When a message is published with <code>retain=true</code>, JMQX stores the latest message for that topic. Any new client that later subscribes to a matching filter (unless MQTT 5.0 sets <code>RH=2</code>) immediately receives that stored state without waiting for the next publish.</p>
<ul>
  <li><strong>Typical uses</strong>: Device online/offline status, target firmware version, and latest configuration snapshots.</li>
  <li><strong>Clearing a retained message</strong>: Publish an empty payload to the same topic with <code>retain=true</code>.</li>
  <li><strong>Automatic expiry</strong>: Retained messages carrying an MQTT 5.0 <code>Message Expiry Interval</code> are automatically cleared once expired and will no longer be sent to new subscribers.</li>
</ul>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.retained.enabled</code></td><td><code>true</code></td><td>Enable or disable retained messages globally</td></tr>
      <tr><td><code>jmqx.retained.maxEntries</code></td><td><code>100000</code></td><td>Maximum number of retained messages kept</td></tr>
      <tr><td><code>jmqx.retained.maxBytes</code></td><td><code>268435456</code> (256 MB)</td><td>Maximum total bytes used by retained messages</td></tr>
      <tr><td><code>jmqx.retained.maxPayloadBytes</code></td><td><code>1048576</code> (1 MB)</td><td>Maximum payload size allowed for a single retained message</td></tr>
      <tr><td><code>jmqx.retained.overflowStrategy</code></td><td><code>evict_lru</code></td><td>Action when limits are reached: <code>evict_lru</code> (evict least-recently used) or <code>reject_new</code> (reject incoming writes)</td></tr>
    </tbody>
  </table>
</div>
`
  },
  {
    id: "storage-session",
    group: "MQTT Protocol & Core",
    title: "Message Persistence & Offline Sessions",
    breadcrumb: "MQTT Protocol & Core / Persistence & Offline Sessions",
    lead: "JMQX includes built-in embedded local storage—no external database required—so offline messages, persistent sessions, QoS delivery state, retained messages, wills, SQL rules, and built-in users survive restarts automatically.",
    source: "jmqx-app/src/main/resources/config/retained.yaml",
    html: `
<h2 id="st-unified">What Persists Automatically &amp; Local Data Directory</h2>
<p>With the default <code>balanced</code> durability mode, JMQX automatically saves the following data to disk and restores it on restart—no external database is needed:</p>
<ul>
  <li><strong>Offline queued messages</strong>: Unexpired messages buffered while a persistent-session client is disconnected.</li>
  <li><strong>Persistent sessions &amp; subscriptions</strong>: Saved subscriptions together with all MQTT 5.0 subscription options (NL / RAP / RH / Subscription Identifier).</li>
  <li><strong>QoS 1 / 2 in-flight state</strong>: Pending outbound and inbound delivery states so acknowledgments survive broker restarts cleanly.</li>
  <li><strong>Retained messages</strong>: The latest <code>retain=true</code> message per topic along with its expiry timestamp.</li>
  <li><strong>Last Will messages</strong>: Registered device wills and their delay/expiry settings when <code>jmqx.will.persist.enabled=true</code> (default).</li>
  <li><strong>SQL rules</strong>: Rules created via the admin console or API are automatically reloaded on startup.</li>
  <li><strong>Built-in user credentials</strong>: Built-in usernames and hashed credentials.</li>
</ul>
<p>All persisted data lives in one local directory, defaulting to <code>data/jmqx-rocksdb</code>. Override it with the <code>jmqx.storage.rocksdb.path</code> property.</p>

<h2 id="st-cfs">Clean Start &amp; Session Expiry Behavior</h2>
<p>How JMQX handles subscriptions and queued messages after a disconnect or restart depends on the client's connection flags:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Connection Settings</th><th>Behavior After Disconnect / Restart</th><th>Best For</th></tr></thead>
    <tbody>
      <tr><td><code>cleanStart=true</code>, <code>sessionExpiry=0</code></td><td>No session or offline queue is kept. Reconnecting clears any prior subscriptions and backlog for that client, and <code>CONNACK</code> returns <code>sessionPresent=false</code></td><td>Live dashboards and ephemeral debugging clients</td></tr>
      <tr><td><code>cleanStart=false</code>, <code>sessionExpiry &gt; 0</code> (finite seconds)</td><td>Subscriptions stay active and offline messages queue until expiry. Reconnecting in time returns <code>sessionPresent=true</code> and drains unexpired messages in order; expired sessions are cleaned up automatically</td><td>Gateways on intermittent links and battery-powered sensors</td></tr>
      <tr><td><code>cleanStart=false</code>, <code>sessionExpiry=0xFFFFFFFF</code></td><td>The session never expires (equivalent to <code>cleanSession=false</code> in MQTT 3.1.1) until the client reconnects with <code>cleanStart=true</code> or an operator clears it</td><td>Critical controllers that must never miss a command</td></tr>
    </tbody>
  </table>
</div>
<div class="callout tip">
  <strong class="callout-title">MQTT 5.0 Best Practice</strong>
  <p>Avoid setting infinite expiry on large fleets of temporary or replaceable devices. Use a practical <code>Session Expiry Interval</code> (such as 1 hour or 24 hours) so retired devices do not hold disk space indefinitely.</p>
</div>

<h2 id="st-durability">Choosing a Durability Mode (<code>jmqx.storage.durability</code>)</h2>
<p>Choose one of three durability modes (case-insensitive) to balance throughput against power-loss protection:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Mode</th><th>Disk Write Behavior</th><th>Speed vs. Power-Loss Safety</th><th>Recommended Use Case</th></tr></thead>
    <tbody>
      <tr><td><code>memory_first</code></td><td>Skips non-critical disk writes; QoS 1/2 state, wills, offline queues, and sessions remain in memory</td><td>Highest throughput and lowest latency; a restart or power loss drops that in-memory state</td><td>Stateless Replicant access nodes and peak-throughput benchmarks</td></tr>
      <tr><td><code>balanced</code> (default)</td><td>Writes asynchronously to local persistent storage without forcing a disk sync on every write</td><td>High throughput with restart safety; survives clean restarts, with only a brief window of exposure during sudden host power loss</td><td>Most production Core nodes and standalone deployments</td></tr>
      <tr><td><code>strict</code></td><td>Forces every write to sync to disk immediately</td><td>Strongest power-loss safety, with higher write latency and lower throughput</td><td>Financial, government, or compliance workloads with strict durability requirements</td></tr>
    </tbody>
  </table>
</div>
<p>You can also tune the background persistence write queue with the <code>jmqx.storage.async.*</code> keys:</p>
<ul>
  <li><code>jmqx.storage.async.enabled</code> (default <code>true</code>): Enables asynchronous persistence for non-critical writes.</li>
  <li><code>jmqx.storage.async.queueCapacity</code> (default <code>20000</code>): Maximum pending tasks allowed in the async write queue.</li>
  <li><code>jmqx.storage.async.workerCount</code> (default <code>2</code>): Number of background writer threads.</li>
  <li><code>jmqx.storage.async.enqueueTimeoutMs</code> (default <code>2</code>): Brief enqueue wait limit (milliseconds) when the queue is full.</li>
</ul>

<h2 id="st-mqueue">Offline Message Queue, Limits &amp; Backup</h2>
<h3>Offline Queue Limits &amp; Overflow Policy</h3>
<p>Each persistent session gets a bounded offline and flow-control queue with a built-in default capacity of <strong><code>1000</code> messages</strong>. When a queue fills up because a device stays offline or drains too slowly, the default policy is <strong><code>DROP_OLDEST</code></strong> (evict the oldest message to keep newer data); the core queue model also defines <code>DROP_NEWEST</code> and <code>DISCONNECT</code>. When the client reconnects with <code>cleanStart=false</code>, JMQX skips and removes expired messages first, then drains the backlog smoothly within the client's <code>Receive Maximum</code> window.</p>

<h3>Backing Up &amp; Restoring the Data Directory</h3>
<p>Back up or move a node's persisted state directly using the directory configured by <code>jmqx.storage.rocksdb.path</code> (default <code>data/jmqx-rocksdb</code>):</p>
<ol>
  <li><strong>Stop the broker or snapshot cleanly</strong>: Shut down JMQX gracefully (to flush buffered writes and release the directory lock), or take an atomic filesystem/volume snapshot.</li>
  <li><strong>Archive the full directory</strong>: Copy every file inside the directory together rather than picking individual files.</li>
  <li><strong>Keep one directory per node</strong>: When restoring to a new host or container, give each JMQX instance its own dedicated directory or PVC—never share one directory across multiple running processes.</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>bash (offline backup and restore of the data directory)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Gracefully stop JMQX
# 2. Archive the data directory (using the default path)
tar -czf jmqx-data-backup-$(date +%Y%m%d-%H%M%S).tar.gz -C data jmqx-rocksdb

# 3. Restore into a dedicated directory on the target node and start
mkdir -p /opt/jmqx/data
tar -xzf jmqx-data-backup-20270101-000000.tar.gz -C /opt/jmqx/data
java -Djmqx.storage.rocksdb.path=/opt/jmqx/data/jmqx-rocksdb \\
     -Djmqx.storage.durability=balanced \\
     -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
`
  }
];
