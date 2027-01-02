export const TUNING_CHAPTERS = [
  {
    id: "best-practices",
    group: "Performance Tuning & Config Reference",
    title: "Performance Tuning, Capacity Planning & Benchmark Guide",
    breadcrumb: "Performance Tuning & Config Reference / Tuning & Benchmark",
    lead: "Covers JVM and Linux kernel tuning, topic and security best practices, single-node capacity sizing, and all 19 CLI flags of the built-in benchmark tool jmqx-bench.",
    source: "jmqx-bench/src/main/java/com/jmqx/bench/JmqxBenchApplication.java",
    html: `
<h2 id="bp-sizing">Single-Node Capacity Reference (JDK 25 + ZGC + Compact Headers)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Target Scale (Connections)</th><th>Recommended Role &amp; Durability</th><th>CPU / Memory</th><th>Key JVM / OS Settings</th></tr></thead>
    <tbody>
      <tr><td>100k connections</td><td>Core or Replicant (<code>balanced</code>)</td><td>4C / 8GB</td><td><code>-Xms4g -Xmx4g -XX:+UseZGC</code></td></tr>
      <tr><td>300k connections</td><td>Replicant (<code>memory_first</code>)</td><td>8C / 16GB</td><td><code>-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders</code></td></tr>
      <tr><td>1M+ connections</td><td>3 Core + N Replicant cluster</td><td>8-16C / 16-32GB per node</td><td>Enable <code>io_uring</code> / <code>epoll</code> + <code>nofile=2097152</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="bp-linux">Linux Kernel Parameters &amp; File Descriptors</h2>
<div class="code-block">
  <div class="code-head"><span>/etc/sysctl.d/99-jmqx.conf</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>fs.file-max = 2097152
fs.nr_open = 2097152
net.core.somaxconn = 65535
net.ipv4.tcp_max_syn_backlog = 65535
net.ipv4.ip_local_port_range = 1024 65535
net.ipv4.tcp_tw_reuse = 1
net.ipv4.tcp_fin_timeout = 15
net.core.rmem_max = 16777216
net.core.wmem_max = 16777216</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>/etc/security/limits.d/jmqx.conf</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>* soft nofile 2097152
* hard nofile 2097152</code></pre>
</div>

<h2 id="bp-guidelines">Production Best Practices Checklist</h2>
<ul>
  <li><strong>Topic Design</strong>: Prefer exact topics for fast subscription matching, and avoid root-level <code>#</code> subscriptions or deeply nested wildcards; enable MQTT 5.0 <code>Topic Alias</code> for high-frequency telemetry to reduce packet header overhead.</li>
  <li><strong>Auth / ACL Protection</strong>: Order auth and ACL chains from fast, high-hit local sources to slower external sources; tune in-memory auth/ACL cache TTL and capacity carefully, and always set timeouts and rate limits on external HTTP providers.</li>
  <li><strong>Rule Engine Isolation</strong>: Do not combine slow external targets (Webhook/JDBC) with critical Republish actions in the same rule; monitor <code>dropped</code> / <code>deadLetter</code> metrics and scale downstream consumers promptly.</li>
  <li><strong>Retained Governance</strong>: Always cap <code>maxEntries</code>, <code>maxBytes</code>, and <code>maxPayloadBytes</code> in production, and keep the default <code>evict_lru</code> overflow strategy to bound memory usage.</li>
  <li><strong>Cluster State Partitioning</strong>: Default <code>routeShards=4</code> / <code>sessionShards=4</code> can be raised to <code>8</code> based on Core CPU cores for write-heavy clusters; mount dedicated low-latency SSDs on Core nodes for persistent local storage.</li>
</ul>

<h2 id="bp-bench"><code>jmqx-bench</code> Complete CLI Reference</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Flag</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>--host</code></td><td><code>127.0.0.1</code></td><td>Target broker hostname or IP</td></tr>
      <tr><td><code>--port</code></td><td><code>1883</code></td><td>Target broker port</td></tr>
      <tr><td><code>--clients</code></td><td><code>10000</code></td><td>Total concurrent clients</td></tr>
      <tr><td><code>--connectRate</code></td><td><code>2000</code></td><td>Maximum CONNECT attempts per second</td></tr>
      <tr><td><code>--connectTimeoutMs</code></td><td><code>5000</code></td><td>TCP connect timeout (milliseconds)</td></tr>
      <tr><td><code>--ioThreads</code></td><td><code>8</code></td><td>Concurrent I/O threads on the benchmark client</td></tr>
      <tr><td><code>--clientPrefix</code></td><td><code>bench-client</code></td><td>Client ID prefix</td></tr>
      <tr><td><code>--keepAliveSeconds</code></td><td><code>120</code></td><td>MQTT KeepAlive interval in seconds</td></tr>
      <tr><td><code>--cleanSession</code></td><td><code>true</code></td><td>Whether to use Clean Session</td></tr>
      <tr><td><code>--subscribe</code></td><td><code>false</code></td><td>Automatically subscribe to <code>topicPrefix/#</code> after connecting</td></tr>
      <tr><td><code>--topicPrefix</code></td><td><code>bench/topic</code></td><td>Benchmark topic prefix</td></tr>
      <tr><td><code>--topicShards</code></td><td><code>1024</code></td><td>Number of publish topic shards</td></tr>
      <tr><td><code>--publishRate</code></td><td><code>0</code></td><td>Messages published per second (<code>0</code> for connection-only test)</td></tr>
      <tr><td><code>--payloadBytes</code></td><td><code>128</code></td><td>Payload size per message in bytes</td></tr>
      <tr><td><code>--qos</code></td><td><code>0</code></td><td>Publish QoS level (supports <code>0</code> / <code>1</code>)</td></tr>
      <tr><td><code>--reportSeconds</code></td><td><code>5</code></td><td>Statistics reporting interval (seconds)</td></tr>
      <tr><td><code>--durationSeconds</code></td><td><code>0</code></td><td>Auto-exit duration in seconds (<code>0</code> runs indefinitely; <code>&gt; 0</code> prints <code>[SUMMARY]</code> and exits)</td></tr>
      <tr><td><code>--measureLatency</code></td><td><code>false</code></td><td>Embed nanosecond timestamp header (<code>payloadBytes &gt;= 16</code>) to report P50/P95/P99/Max latency</td></tr>
      <tr><td><code>--subscribeMode</code></td><td><code>wildcard</code></td><td>Subscription mode: <code>wildcard</code> (<code>topicPrefix/#</code>) or <code>exact</code> (1:1 per shard)</td></tr>
    </tbody>
  </table>
</div>

<h3>Common Benchmark Scenarios</h3>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Scenario 1: 10k idle connection ramp-up
./mvnw -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"

# Scenario 2: QoS 0 high-throughput publish &amp; fan-out
./mvnw -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=50000 --payloadBytes=128 --qos=0"

# Scenario 3: QoS 1 persistent throughput
./mvnw -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=20000 --payloadBytes=256 --qos=1"

# Scenario 4: JMH hot-path microbenchmarks (forked JVM, matching CI bench.yml)
./mvnw -B -pl jmqx-bench -am -DskipTests install
./mvnw -B -pl jmqx-bench dependency:build-classpath -Dmdep.outputFile=target/bench.cp
java -cp "jmqx-bench/target/classes:$(cat jmqx-bench/target/bench.cp)" \\
  org.openjdk.jmh.Main BrokerHotPathBenchmark

# Optional quick in-process smoke run
./mvnw -B -pl jmqx-bench exec:java \\
  -Dexec.mainClass=org.openjdk.jmh.Main \\
  -Dexec.args="BrokerHotPathBenchmark -f 0 -wi 1 -i 1 -r 100ms -w 100ms"</code></pre>
</div>
<p>See <a href="https://github.com/lcwSeven/jmqx/blob/master/docs/BENCHMARKS.md" target="_blank" rel="noreferrer noopener">docs/BENCHMARKS.md ↗</a> for the full reproducible benchmark report and client interoperability matrix (one-command runner: <a href="https://github.com/lcwSeven/jmqx/blob/master/scripts/bench/run-reproducible-bench.sh" target="_blank" rel="noreferrer noopener">scripts/bench/run-reproducible-bench.sh ↗</a>). Automated JMH regression thresholds run on schedule and manual dispatch via <a href="https://github.com/lcwSeven/jmqx/blob/master/.github/workflows/bench.yml" target="_blank" rel="noreferrer noopener">.github/workflows/bench.yml ↗</a>.</p>
`
  },
  {
    id: "config",
    group: "Performance Tuning & Config Reference",
    title: "Complete Configuration Reference (All 9 YAML Files)",
    breadcrumb: "Performance Tuning & Config Reference / Configuration Reference",
    lead: "Precedence order: JVM -D > jmqx.yaml (override layer) > config/*.yaml (module defaults) > code defaults. Every key below is verified against the repository's default YAML files for production operations.",
    source: "jmqx-app/src/main/resources/config/",
    html: `
<h2 id="cfg-broker">1. <code>config/broker.yaml</code> (Network, TLS &amp; Rate Limiting)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.transport.type</code></td><td><code>auto</code></td><td>Network transport mode: <code>auto / io_uring / epoll / kqueue / nio</code></td></tr>
      <tr><td><code>jmqx.broker.host</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>1883</code></td><td>MQTT TCP bind address and port</td></tr>
      <tr><td><code>jmqx.broker.bossThreads</code> / <code>workerThreads</code></td><td><code>1</code> / <code>0</code></td><td>Accept and I/O worker thread counts (<code>0</code> defaults to CPU×2)</td></tr>
      <tr><td><code>jmqx.broker.readerIdleSeconds</code></td><td><code>120</code></td><td>Default read idle timeout (overridden by KeepAlive×1.5 once connected)</td></tr>
      <tr><td><code>jmqx.broker.maxQos</code></td><td><code>2</code></td><td>Maximum QoS supported by the broker (0/1/2)</td></tr>
      <tr><td><code>jmqx.broker.publish.noLocalEnabled</code></td><td><code>false</code></td><td>Broker-wide loopback suppression (not MQTT behaviour); the MQTT 5 No Local subscription option is honoured regardless of this switch</td></tr>
      <tr><td><code>jmqx.broker.maxSubscriptionsPerClient</code></td><td><code>1000</code></td><td>Maximum subscriptions per client</td></tr>
      <tr><td><code>jmqx.broker.maxWillPayloadBytes</code></td><td><code>1048576</code></td><td>Maximum Last Will payload size (1 MB)</td></tr>
      <tr><td><code>jmqx.broker.websocket.enabled</code> / <code>port</code> / <code>path</code></td><td><code>true</code> / <code>8083</code> / <code>/mqtt</code></td><td>WebSocket listener toggle, port, and path</td></tr>
      <tr><td><code>jmqx.broker.mqtts.enabled</code> / <code>port</code></td><td><code>false</code> / <code>8883</code></td><td>MQTTS (TLS) toggle and port</td></tr>
      <tr><td><code>jmqx.broker.wss.enabled</code> / <code>port</code> / <code>path</code></td><td><code>false</code> / <code>8084</code> / <code>/mqtt</code></td><td>WSS (TLS) toggle, port, and path</td></tr>
      <tr><td><code>jmqx.broker.tls.certChainFile</code> / <code>privateKeyFile</code></td><td>empty</td><td>Shared PEM certificate chain and private key paths for MQTTS/WSS</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.clientId.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>Per-clientId publish rate limit (messages per second)</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.ip.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>Per-IP publish rate limit (messages per second)</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.publish.strategy</code></td><td><code>fixed_window</code></td><td>Publish rate-limit algorithm: <code>fixed_window / sliding_window / token_bucket</code></td></tr>
      <tr><td><code>jmqx.broker.rateLimit.connect.enabled</code> / <code>globalPerSecond</code> / <code>ipPerSecond</code></td><td><code>false</code> / <code>0</code> / <code>0</code></td><td>Global and per-IP CONNECT rate limiting against reconnect storms</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.cleanupIntervalSeconds</code> / <code>idleSeconds</code></td><td><code>60</code> / <code>300</code></td><td>Stale rate-limit counter cleanup interval and idle threshold (seconds)</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-storage">2. <code>config/retained.yaml</code> &amp; <code>shared.yaml</code> (Persistent Storage &amp; Shared Subscriptions)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.storage.rocksdb.path</code></td><td><code>data/jmqx-rocksdb</code></td><td>Local directory for persistent broker storage</td></tr>
      <tr><td><code>jmqx.storage.durability</code></td><td><code>balanced</code></td><td>Durability policy: <code>strict</code> (sync every write) / <code>balanced</code> (default) / <code>memory_first</code> (highest throughput)</td></tr>
      <tr><td><code>jmqx.storage.async.enabled</code> / <code>queueCapacity</code> / <code>workerCount</code></td><td><code>true</code> / <code>20000</code> / <code>2</code></td><td>Async persistent write queue toggle, capacity, and worker threads</td></tr>
      <tr><td><code>jmqx.retained.enabled</code></td><td><code>true</code></td><td>Enable Retained messages</td></tr>
      <tr><td><code>jmqx.retained.maxEntries</code> / <code>maxBytes</code> / <code>maxPayloadBytes</code></td><td><code>100000</code> / <code>256MB</code> / <code>1MB</code></td><td>Retained entry count, total memory, and per-message payload limits</td></tr>
      <tr><td><code>jmqx.retained.overflowStrategy</code></td><td><code>evict_lru</code></td><td>Overflow policy: <code>evict_lru</code> (evict least recently used) / <code>reject_new</code> (reject new writes)</td></tr>
      <tr><td><code>jmqx.will.persist.enabled</code></td><td><code>true</code></td><td>Persist Last Will messages on disk across restarts</td></tr>
      <tr><td><code>jmqx.shared.maxSubscribersPerGroup</code></td><td><code>1000</code></td><td>Maximum subscribers allowed per shared subscription group</td></tr>
      <tr><td><code>jmqx.shared.slowConsumerStrikeThreshold</code></td><td><code>3</code></td><td>Consecutive backpressure strikes before removing a slow consumer</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-cluster">3. <code>config/cluster.yaml</code> (Cluster, State Replication &amp; Discovery)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.node.id</code></td><td><code>node-1</code></td><td>Unique node ID within the cluster</td></tr>
      <tr><td><code>jmqx.cluster.role</code></td><td><code>core</code></td><td>Node role: <code>core</code> (state and persistence) or <code>replicant</code> (client access and forwarding)</td></tr>
      <tr><td><code>jmqx.cluster.coreEndpoints</code></td><td><code>127.0.0.1:7800</code></td><td>Core seed address list (supports <code>dns://service:port</code>)</td></tr>
      <tr><td><code>jmqx.cluster.core.bindHost</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>7800</code></td><td>Core node cluster metadata bind address and port</td></tr>
      <tr><td><code>jmqx.cluster.netty.requestTimeoutMs</code> / <code>reconnectBackoffMs</code></td><td><code>3000</code> / <code>1000</code></td><td>Inter-node request timeout and reconnect backoff (ms)</td></tr>
      <tr><td><code>jmqx.cluster.netty.ackBatchSize</code> / <code>ackFlushIntervalMs</code></td><td><code>64</code> / <code>200</code></td><td>Incremental sync ACK batch size and flush interval (ms)</td></tr>
      <tr><td><code>jmqx.cluster.netty.replicantMaxInFlightEvents</code> / <code>PushBatchSize</code></td><td><code>2048</code> / <code>256</code></td><td>Sync in-flight flow-control window and push batch limit</td></tr>
      <tr><td><code>jmqx.cluster.nodeDownCleanupDelayMs</code></td><td><code>15000</code></td><td>Grace window before removing routes for a disconnected node (ms)</td></tr>
      <tr><td><code>jmqx.cluster.replay.maxEvents</code></td><td><code>200000</code></td><td>Metadata catch-up buffer cap for reconnecting nodes</td></tr>
      <tr><td><code>jmqx.cluster.membership.enabled</code> / <code>heartbeatIntervalMs</code> / <code>leaseTtlMs</code></td><td><code>true</code> / <code>5000</code> / <code>15000</code></td><td>Dynamic member discovery toggle, heartbeat interval, and lease TTL (ms)</td></tr>
      <tr><td><code>jmqx.cluster.message.bindHost</code> / <code>port</code> / <code>stripesPerPeer</code></td><td><code>0.0.0.0</code> / <code>7900</code> / <code>4</code></td><td>Message forwarding listener; <code>stripesPerPeer</code> sets parallel connections opened to each peer node for message forwarding (ordered by topic)</td></tr>
      <tr><td><code>jmqx.cluster.dispatch.async.queueCapacity</code> / <code>workerCount</code></td><td><code>100000</code> / <code>4</code></td><td>Cross-node async forwarding queue capacity and worker threads</td></tr>
      <tr><td><code>jmqx.cluster.raft.groupId</code> / <code>routeShards</code> / <code>sessionShards</code></td><td><code>jmqx-metadata</code> / <code>4</code> / <code>4</code></td><td>Cluster state group ID and number of cluster state partitions for routing and session replication</td></tr>
      <tr><td><code>jmqx.cluster.raft.serverId</code> / <code>initialConf</code></td><td><code>127.0.0.1:17800</code></td><td>Replication address and initial cluster members (must not be <code>0.0.0.0</code>)</td></tr>
      <tr><td><code>jmqx.cluster.raft.electionTimeoutMs</code> / <code>snapshotIntervalSecs</code></td><td><code>1000</code> / <code>1800</code></td><td>Leader election timeout (ms) and compacted state machine snapshot / log truncation interval (seconds; set <code>0</code> to disable periodic snapshots)</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-sec-rules-admin">4. <code>security-*.yaml</code>, <code>bridge.yaml</code>, <code>rules.yaml</code> &amp; <code>admin.yaml</code></h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.auth.chain</code> / <code>cacheMillis</code></td><td>empty / <code>60000</code></td><td>Authentication provider order and in-memory auth cache TTL (ms, cap 200k entries)</td></tr>
      <tr><td><code>jmqx.acl.chain</code> / <code>defaultAllow</code> / <code>cacheMillis</code></td><td>empty / <code>false</code> / <code>60000</code></td><td>ACL provider order, default fallback policy, and in-memory ACL cache TTL (ms, cap 500k entries)</td></tr>
      <tr><td><code>jmqx.bridge.enabled</code> / <code>types</code></td><td><code>false</code> / <code>kafka,rocketmq,mysql</code></td><td>Legacy message bridge toggle and target types</td></tr>
      <tr><td><code>jmqx.rules.enabled</code> / <code>jmqx.rules.file</code></td><td><code>true</code> / empty</td><td>Rule engine toggle and external declarative YAML rules file path</td></tr>
      <tr><td><code>jmqx.admin.panel.enabled</code> / <code>port</code> / <code>basePath</code></td><td><code>true</code> / <code>18081</code> / <code>/admin</code></td><td>Admin console, API v2, and <code>/metrics</code> endpoint; binds <code>127.0.0.1</code> by default (<code>jmqx.admin.panel.host</code>), HTTPS available via <code>jmqx.admin.panel.tls.enabled</code></td></tr>
      <tr><td><code>jmqx.admin.auth.username</code> / <code>password</code> / <code>role</code></td><td><code>admin</code> / <em>generated on first start</em> / <code>super_admin</code></td><td>Admin account; the password is generated and printed once on first start, or set via <code>jmqx.admin.auth.password</code> (first start only; afterwards the one changed in the console applies)</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
