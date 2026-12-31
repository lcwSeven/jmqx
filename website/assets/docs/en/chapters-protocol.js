export const PROTOCOL_CHAPTERS = [
  {
    id: "features",
    group: "MQTT Protocol & Core",
    title: "MQTT 3.1.1 & 5.0 Protocol Features",
    breadcrumb: "MQTT Protocol & Core / Protocol Features",
    lead: "JMQX v2.2 is fully compatible with MQTT 3.1.1 and deeply aligned with the core MQTT 5.0 specification, covering session management, flow-control backpressure, topic aliases, subscription options, property pass-through, and graceful disconnect.",
    source: "jmqx-core/src/main/java/com/jmqx/broker/core/MqttBrokerMessageHandler.java",
    html: `
<h2 id="mqtt-matrix">Protocol Capability Matrix</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Feature</th><th>MQTT 3.1.1</th><th>MQTT 5.0</th><th>JMQX Implementation Details</th></tr></thead>
    <tbody>
      <tr><td>QoS 0 / 1 / 2</td><td>✓</td><td>✓</td><td>Capped by <code>jmqx.broker.maxQos</code>; QoS 1/2 are persisted in <code>cf_qos1</code> / <code>cf_qos2</code></td></tr>
      <tr><td>Clean Start / Session Expiry</td><td>Clean Session</td><td>✓</td><td>Supports <code>0</code> (immediate cleanup), finite seconds (timer wheel expiry), and <code>0xFFFFFFFF</code> (never expire)</td></tr>
      <tr><td>Server-Assigned ClientId</td><td>—</td><td>✓</td><td>Empty <code>clientId</code> connections receive an auto-generated unique ID via <code>ASSIGNED_CLIENT_IDENTIFIER</code></td></tr>
      <tr><td>Dynamic KeepAlive</td><td>✓</td><td>✓</td><td>Dynamically replaces the channel <code>IdleStateHandler</code> with <code>ceil(keepAlive * 1.5)</code> seconds</td></tr>
      <tr><td>Topic Alias</td><td>—</td><td>✓</td><td>Per-connection <code>TopicAliasTable</code> (default limit 64); disconnects on out-of-range or unbound alias</td></tr>
      <tr><td>Receive Maximum</td><td>—</td><td>✓</td><td>Tracks outbound QoS 1/2 in-flight count per connection; excess messages queue in bounded <code>MQueue</code> and drain as ACKs free slots</td></tr>
      <tr><td>Maximum Packet Size</td><td>—</td><td>✓</td><td>Automatically skips outbound packets exceeding the client's declared maximum size</td></tr>
      <tr><td>Will Delay Interval</td><td>—</td><td>✓</td><td>Effective delay is <code>min(willDelay, sessionExpiry)</code>, scheduled by <code>HashedWheelTimer</code></td></tr>
      <tr><td>Message Expiry Interval</td><td>—</td><td>✓</td><td>Supports <code>PUBLICATION_EXPIRY_INTERVAL</code> with lazy expiration cleanup on offline/Retained/MQueue reads</td></tr>
      <tr><td>Subscription Options (NL/RAP/RH/SubId)</td><td>—</td><td>✓</td><td>Supports <code>No Local</code>, <code>Retain As Published</code>, <code>Retain Handling 0/1/2</code>, and <code>Subscription Identifier</code></td></tr>
      <tr><td>Property Pass-Through</td><td>—</td><td>✓</td><td>Forwards <code>User Properties</code>, <code>Payload Format Indicator</code>, <code>Content Type</code>, <code>Response Topic</code>, and <code>Correlation Data</code></td></tr>
      <tr><td>DISCONNECT Reason Code</td><td>No will on disconnect</td><td>✓</td><td><code>0x04</code> still publishes the will message; node drain actively sends <code>0x8B</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="mqtt-will">Will Messages & Delayed Publishing</h2>
<p>When <code>jmqx.will.persist.enabled=true</code> (default), will messages are persisted in the <code>cf_will</code> column family of the unified RocksDB engine (the v2 binary format stores both <code>willDelayIntervalSeconds</code> and <code>messageExpiryIntervalSeconds</code>).</p>
<ul>
  <li><strong>Clean disconnect</strong>: Sending <code>DISCONNECT</code> in MQTT 3.1.1 or <code>DISCONNECT(0x00)</code> in MQTT 5.0 suppresses the will message and deletes the stored record.</li>
  <li><strong>Abnormal disconnect or <code>DISCONNECT(0x04)</code></strong>: If a will message exists, it is scheduled on <code>BrokerTimerWheel</code> with <code>effectiveWillDelay = min(willDelay, sessionExpiry)</code>. If the client reconnects within the delay window, the timer is cancelled immediately and the will is not published.</li>
  <li><strong>Oversized payload protection</strong>: Will payloads exceeding <code>jmqx.broker.maxWillPayloadBytes</code> (default <code>1 MB</code>) are rejected during <code>CONNECT</code>.</li>
</ul>

<h2 id="mqtt-subopts">MQTT 5.0 Subscription Option Semantics</h2>
<ul>
  <li><strong><code>No Local (NL=1)</code></strong>: Skips delivery if the publisher and subscriber share the same <code>clientId</code>.</li>
  <li><strong><code>Retain As Published (RAP=1)</code></strong>: Preserves the original packet's <code>retain</code> flag when forwarding; when <code>0</code>, forwarded normal deliveries force <code>retain=false</code>.</li>
  <li><strong><code>Retain Handling (RH)</code></strong>: <code>0</code> = send matching retained messages on every SUBSCRIBE; <code>1</code> = send only if the subscription does not already exist; <code>2</code> = never send retained messages.</li>
  <li><strong><code>Subscription Identifier</code></strong>: Stored alongside the subscription (and persisted in <code>cf_session</code>), then written back as an MQTT 5.0 property on outbound delivery.</li>
</ul>

<div class="callout note">
  <strong class="callout-title">Stale Connection Cleanup Protection</strong>
  <p>When a duplicate <code>clientId</code> reconnects and kicks the previous connection, <code>onDisconnect</code> strictly checks <code>session.channel() == channel</code> so a late TCP disconnect callback from the old socket cannot mistakenly delete the new connection's active session or subscriptions.</p>
</div>
`
  },
  {
    id: "routing-shared",
    group: "MQTT Protocol & Core",
    title: "Two-Tier Routing, Shared Subscriptions & Retained",
    breadcrumb: "MQTT Protocol & Core / Routing & Retained",
    lead: "Explore how JMQX v2 achieves high-throughput, low-latency fan-out through two-tier routing indices, lock-free shared subscription snapshots, pre-encoded QoS 0 wire frames, and prefix-indexed retained message storage.",
    source: "jmqx-core/src/main/java/com/jmqx/broker/core/PublishRouter.java",
    html: `
<h2 id="route-two-tier">Two-Tier Local Subscription Registry (<code>LocalSubscriptionRegistry</code>)</h2>
<p>Earlier designs used a single monolithic Trie that pre-allocated five <code>ConcurrentHashMap</code> instances per node and called regex-based <code>String.split("/")</code>, causing severe heap bloat and GC pressure under massive unique device topics. v2 replaces it with a two-tier layout:</p>
<ul>
  <li><strong>Tier 1 — O(1) exact-topic hash table</strong>: Topics without <code>+</code> / <code>#</code> are looked up directly in a <code>ConcurrentHashMap</code>. When a topic has only one subscriber, the object reference is stored directly with <strong>zero <code>Set</code> allocation</strong>.</li>
  <li><strong>Tier 2 — Lazily initialized, regex-free wildcard Trie</strong>: Only topic filters containing wildcards enter the Trie. Child maps are created on demand, and the zero-allocation <code>TopicMatcher</code> scans segments using <code>indexOf('/')</code>.</li>
</ul>

<h2 id="route-zerocopy">Zero-Copy Routing & Pre-Encoded QoS 0 Broadcasts</h2>
<p><code>PublishRouter</code> applies two levels of memory optimization for one-to-many fan-out:</p>
<ol>
  <li><strong><code>RoutablePayload</code> reference-counted pass-through</strong>: Inbound <code>PUBLISH</code> payloads are wrapped via <code>ByteBuf.retainedSlice()</code> instead of immediately copied into a heap <code>byte[]</code>. Materialization happens only when actually required (e.g., disk persistence or cross-node forwarding).</li>
  <li><strong><code>MqttPublishFrameEncoder</code> pre-encoded wire frames</strong>: For QoS 0 fan-out without per-subscriber diverging properties, the complete wire frame is encoded <strong>only once</strong> per protocol version (MQTT 3.1.1 / 5.0), and every target channel shares a <code>retainedDuplicate()</code> for direct write.</li>
</ol>

<h2 id="route-shared">Lock-Free Shared Subscriptions (<code>$share/{group}/{topicFilter}</code>)</h2>
<p><code>SharedSubscriptionManager</code> atomically swaps an immutable <code>volatile String[]</code> snapshot array when writers update group membership. Round-robin consumer selection on the message hot path requires <strong>zero locks and zero <code>ArrayList</code> copies</strong>.</p>
<ul>
  <li><strong>Per-group capacity limit</strong>: Bounded by <code>jmqx.shared.maxSubscribersPerGroup</code> (default <code>1000</code>).</li>
  <li><strong>Slow-consumer eviction</strong>: When a selected subscriber is consecutively unwritable (<code>!channel.isWritable()</code>) for <code>jmqx.shared.slowConsumerStrikeThreshold</code> times (default <code>3</code>), it is automatically evicted from the dispatch snapshot to protect group throughput.</li>
  <li><strong>Single-pass global routing</strong>: <code>DefaultGlobalSubscriptionRegistry</code> maintains a two-tier exact + share-aware wildcard Trie guarded by optimistic <code>StampedLock</code> reads, returning all remote regular nodes and shared-group candidates in a single traversal and eliminating the legacy O(G) scan.</li>
</ul>

<h2 id="route-retained">Retained Messages & Prefix Index</h2>
<p><code>RocksDbRetainedMessageStore</code> maintains an in-memory <code>RetainedTopicIndex</code> (a lightweight Trie guarded by <code>StampedLock</code>). Wildcard subscriptions resolve matching topics by prefix and fetch values directly by key, eliminating legacy full-table <code>seekToFirst()</code> scans.</p>
<ul>
  <li><strong>TTL expiration</strong>: Supports MQTT 5.0 <code>PUBLICATION_EXPIRY_INTERVAL</code>, lazily checking and deleting expired keys on read.</li>
  <li><strong>Memory & payload bounds</strong>: Protected by <code>maxEntries</code> (100,000), <code>maxBytes</code> (256 MB), <code>maxPayloadBytes</code> (1 MB), and <code>overflowStrategy</code> (<code>evict_lru</code> / <code>reject_new</code>) to prevent memory exhaustion.</li>
</ul>
`
  },
  {
    id: "storage-session",
    group: "MQTT Protocol & Core",
    title: "Unified 9-CF RocksDB & Session Persistence",
    breadcrumb: "MQTT Protocol & Core / Storage & Session",
    lead: "UnifiedRocksDbEngine consolidates 5+ previously separate RocksDB instances into a single instance with 9 column families sharing one Block Cache, Write Buffer Manager, and Bloom Filter, while enabling restart-safe persistence for offline MQueues and session subscription snapshots.",
    source: "jmqx-core/src/main/java/com/jmqx/store/rocksdb/UnifiedRocksDbEngine.java",
    html: `
<h2 id="st-unified">Single-Instance Architecture & Shared Resources</h2>
<ul>
  <li><strong>Default path</strong>: <code>data/jmqx-rocksdb</code> (configured via <code>jmqx.storage.rocksdb.path</code>)</li>
  <li><strong>Shared 64 MB <code>LRUCache</code></strong>: Hot data blocks plus index and filter blocks share a unified LRU cache (<code>pinL0FilterAndIndexBlocksInCache=true</code>).</li>
  <li><strong>Shared 64 MB <code>WriteBufferManager</code></strong>: Caps total MemTable memory across all 9 column families to prevent OOM.</li>
  <li><strong>10-bit <code>BloomFilter</code> + LZ4 compression</strong>: Significantly reduces point-lookup read amplification and disk footprint.</li>
  <li><strong>Safe shutdown order</strong>: JNI resources are released strictly in reverse order: <code>CF Handles → DB → WriteOptions → Options → WriteBufferManager → Filter → Cache</code>.</li>
</ul>

<h2 id="st-cfs">Complete 9 Column-Family Reference</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Column Family</th><th>Owning Component</th><th>Key Format / Description</th></tr></thead>
    <tbody>
      <tr><td><code>default</code></td><td>RocksDB default</td><td>System-reserved column family</td></tr>
      <tr><td><code>cf_retained</code></td><td><code>RocksDbRetainedMessageStore</code></td><td><code>topic</code> → v1/v2 record (including <code>expireAtMs</code>)</td></tr>
      <tr><td><code>cf_qos1</code></td><td><code>RocksDbQos1InflightStore</code></td><td>Outbound QoS 1 in-flight packets; supports key-only recovery of <code>maxPacketId</code> on startup</td></tr>
      <tr><td><code>cf_qos2</code></td><td><code>RocksDbQos2InflightStore</code></td><td>Inbound/outbound QoS 2 in-flight state machine</td></tr>
      <tr><td><code>cf_will</code></td><td><code>RocksDbWillMessageStore</code></td><td><code>clientId</code> → v1/v2 will record (including <code>willDelay</code> and <code>messageExpiry</code>)</td></tr>
      <tr><td><code>cf_mqueue</code></td><td><code>RocksDbOfflineMQueueStore</code></td><td><code>UTF-8(clientId) + 0x00 + 8-byte seq</code> for ordered prefix scans</td></tr>
      <tr><td><code>cf_session</code></td><td><code>RocksDbPersistentSessionStore</code></td><td><code>UTF-8(clientId)</code> → full list of MQTT 5.0 <code>SubscriptionOptions</code></td></tr>
      <tr><td><code>cf_admin</code></td><td><code>RocksDbRuleStore</code></td><td><code>rule:&lt;ruleId&gt;</code> → raw JSON rule definition, automatically restored on restart</td></tr>
      <tr><td><code>cf_builtin_auth</code></td><td><code>UnifiedBuiltInUserStore</code></td><td><code>principal</code> → hashed credentials, resident handle + in-memory read-through cache</td></tr>
    </tbody>
  </table>
</div>

<h2 id="st-durability">Three Durability Modes (<code>jmqx.storage.durability</code>)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Mode</th><th>WAL / fsync</th><th>Offline MQueue &amp; Session Persistence</th><th>Recommended Use Case</th></tr></thead>
    <tbody>
      <tr><td><code>strict</code></td><td>Forced fsync on every write</td><td>Enabled</td><td>Financial and government workloads requiring strict durability</td></tr>
      <tr><td><code>balanced</code> (default)</td><td>Write WAL, async flush</td><td>Enabled</td><td>Most production Core nodes</td></tr>
      <tr><td><code>memory_first</code></td><td>Skips non-critical disk writes</td><td>Disabled (in-memory only)</td><td>Stateless Replicant edge nodes and peak-throughput benchmarks</td></tr>
    </tbody>
  </table>
</div>

<h2 id="st-mqueue">Offline Message Queue (<code>MQueue</code>) & Restart Recovery</h2>
<p>Each session maintains a bounded <code>OfflineMessageQueue</code> (default capacity <code>1000</code>) with three overflow policies: <code>DROP_OLDEST</code> (default; also deletes evicted records asynchronously from RocksDB), <code>DROP_NEWEST</code>, and <code>DISCONNECT</code>.</p>
<p>When a client reconnects with <code>cleanStart=false</code> (even after a broker restart):</p>
<ol>
  <li><code>RocksDbPersistentSessionStore.load(clientId)</code> restores subscriptions and full MQTT 5.0 options (if past <code>expireAtMs</code>, it lazily deletes the entry and returns empty).</li>
  <li><code>CONNACK</code> sets <code>sessionPresent=true</code>.</li>
  <li><code>RocksDbOfflineMQueueStore.loadAll(clientId)</code> loads all unexpired offline messages in order, skipping and batch-deleting expired entries.</li>
  <li>The client drains backlogged messages smoothly within its <code>Receive Maximum</code> window, removing each record from <code>cf_mqueue</code> as it is delivered.</li>
</ol>
<p>When a client reconnects with <code>cleanStart=true</code> or its session expiry interval reaches zero, all records for that client in <code>cf_session</code> and <code>cf_mqueue</code> are cleaned up automatically without affecting other clients.</p>
`
  }
];
