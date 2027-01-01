export const OPS_CHAPTERS = [
  {
    id: "deployment",
    group: "Deployment, Clustering & Operations",
    title: "Multi-Node Cluster Deployment & TLS Configuration",
    breadcrumb: "Deployment, Clustering & Operations / Cluster Deployment",
    lead: "A 3 Core + N Replicant topology is recommended for production. This guide covers the full port matrix, per-node launch templates, state partition settings, and enabling TLS for MQTTS and WSS.",
    source: "jmqx-app/src/main/resources/config/cluster.yaml",
    html: `
<h2 id="dep-ports">Complete Port Matrix (8 Ports)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Port</th><th>Config Key</th><th>Purpose</th><th>Security Zone</th></tr></thead>
    <tbody>
      <tr><td><code>1883</code></td><td><code>jmqx.broker.port</code></td><td>MQTT over TCP</td><td>Public / LB</td></tr>
      <tr><td><code>8883</code></td><td><code>jmqx.broker.mqtts.port</code></td><td>MQTTS (TLS)</td><td>Public / LB</td></tr>
      <tr><td><code>8083</code></td><td><code>jmqx.broker.websocket.port</code></td><td>MQTT over WS (path <code>/mqtt</code>)</td><td>Public / LB</td></tr>
      <tr><td><code>8084</code></td><td><code>jmqx.broker.wss.port</code></td><td>MQTT over WSS (TLS)</td><td>Public / LB</td></tr>
      <tr><td><code>7800</code></td><td><code>jmqx.cluster.core.port</code></td><td>Cluster state replication</td><td>Cluster internal only</td></tr>
      <tr><td><code>7900</code></td><td><code>jmqx.cluster.message.port</code></td><td>Inter-node messaging</td><td>Cluster internal only</td></tr>
      <tr><td><code>17800</code></td><td><code>jmqx.cluster.raft.serverId</code></td><td>Cluster consensus &amp; leader election</td><td>Core internal only</td></tr>
      <tr><td><code>18081</code></td><td><code>jmqx.admin.panel.port</code></td><td>Console, API v2, probes, <code>/metrics</code></td><td>Internal / Monitoring</td></tr>
    </tbody>
  </table>
</div>

<h2 id="dep-cluster">3 Core + N Replicant Bare-Metal / VM Launch Example</h2>
<p>Assuming three Core IPs <code>10.0.0.11 / 10.0.0.12 / 10.0.0.13</code> and one Replicant IP <code>10.0.0.21</code>:</p>
<div class="code-block">
  <div class="code-head"><span>Core Node 1 (core-1 @ 10.0.0.11)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.node.id=core-1 \\
  -Djmqx.cluster.role=core \\
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \\
  -Djmqx.cluster.raft.routeShards=4 \\
  -Djmqx.cluster.raft.sessionShards=4 \\
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \\
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \\
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \\
  -Djmqx.storage.durability=balanced \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>Replicant Node (replicant-1 @ 10.0.0.21)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.node.id=replicant-1 \\
  -Djmqx.cluster.role=replicant \\
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \\
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \\
  -Djmqx.storage.durability=memory_first \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
<div class="callout warning">
  <strong class="callout-title">Critical Note</strong>
  <p><code>jmqx.cluster.raft.serverId</code> must be a real IP or FQDN routable by the other Core nodes - <strong>never</strong> use <code>0.0.0.0</code>. Setting both <code>routeShards</code> and <code>sessionShards</code> to <code>0</code> falls back to a single unsharded consensus group; keep the default of <code>4</code> state partitions in production to spread write load.</p>
</div>

<h2 id="dep-tls">Enabling MQTTS (8883) &amp; WSS (8884) TLS</h2>
<p>MQTTS and WSS share the same PEM certificate configuration. Ensure the private key file is readable only by the OS user running JMQX:</p>
<div class="code-block">
  <div class="code-head"><span>config/broker.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  broker:
    mqtts:
      enabled: true
      port: 8883
    wss:
      enabled: true
      port: 8884
      path: /mqtt
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""</code></pre>
</div>
`
  },
  {
    id: "kubernetes",
    group: "Deployment, Clustering & Operations",
    title: "Production Kubernetes Deployment & Zero-Downtime Upgrades",
    breadcrumb: "Deployment, Clustering & Operations / Kubernetes",
    lead: "The deploy/k8s/ directory provides ready-to-use manifests for the Core StatefulSet, Replicant Deployment + HPA, and headless service discovery, with built-in /healthz, /readyz, and preStop graceful connection draining.",
    source: "deploy/k8s/jmqx-core-statefulset.yaml",
    html: `
<h2 id="k8s-apply">One-Command Deployment Manifests</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Deploy 3-replica Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 2. Deploy autoscaling Replicant Deployment + HPA (2-20 replicas, CPU 70%) + LB Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 3. Deploy Prometheus ServiceMonitor
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 4. Check rollout status and cluster membership
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz</code></pre>
</div>

<h2 id="k8s-dns"><code>dns://</code> Dynamic Cluster Discovery</h2>
<p>Both Replicant and Core nodes discover all Core peers automatically by resolving Headless Service A records via <code>-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800</code>. Meanwhile, cluster membership heartbeats renew leases every 5 seconds (15-second TTL) and dynamically refresh the inter-node forwarding directory, eliminating manual maintenance of static <code>nodeEndpoints</code>.</p>

<h2 id="k8s-drain">Zero-Downtime Rolling Upgrades &amp; Graceful Drain Sequence</h2>
<ol>
  <li><strong>Trigger Drain</strong>: Before a Pod receives the termination signal, Kubernetes executes <code>lifecycle.preStop</code>, calling <code>POST http://127.0.0.1:18081/api/v2/node/drain</code> (default <code>500 conn/s</code>).</li>
  <li><strong>Remove from Traffic</strong>: Once the draining flag is set, <code>GET /readyz</code> immediately returns <code>HTTP 503 {"status":"DRAINING","remainingSessions":...}</code>, new <code>CONNECT</code> requests receive Server Unavailable, and load balancers stop routing new traffic to the Pod.</li>
  <li><strong>Smooth Migration</strong>: The node sends rate-limited <code>DISCONNECT(0x8B)</code> frames to existing MQTT 5.0 connections, guiding clients to reconnect evenly across healthy nodes without triggering reconnect storms.</li>
  <li><strong>Cluster Notification</strong>: Heartbeats broadcast <code>draining=true</code> cluster-wide. The process exits cleanly once connections reach zero or before <code>terminationGracePeriodSeconds: 90</code> expires.</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>Manual Drain Trigger &amp; Progress Check</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>curl -u admin:public -X POST http://127.0.0.1:18081/api/v2/node/drain \\
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:public http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"ratePerSecond":500,...}</code></pre>
</div>
`
  },
  {
    id: "observability",
    group: "Deployment, Clustering & Operations",
    title: "Monitoring, Alerting, REST API v2 & Console",
    breadcrumb: "Deployment, Clustering & Operations / Observability & API v2",
    lead: "Includes a built-in Prometheus metrics endpoint, a ready-to-import Grafana dashboard (deploy/monitoring/grafana-dashboard.json), Alertmanager rules, REST API v2, and an embedded Web management console.",
    source: "deploy/monitoring/prometheus-servicemonitor.yaml",
    html: `
<h2 id="obs-metrics">Core Prometheus Metrics (<code>/metrics</code>)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Metric</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx_connections_active</code></td><td>Current active TCP / WS connections</td></tr>
      <tr><td><code>jmqx_sessions_active</code></td><td>Current online sessions</td></tr>
      <tr><td><code>jmqx_bytes_inbound</code> / <code>jmqx_bytes_outbound</code></td><td>Cumulative inbound / outbound bytes (use <code>rate(...[1m])</code>)</td></tr>
      <tr><td><code>jmqx_retained_entries</code> / <code>bytes</code> / <code>evicted</code></td><td>Retained message count, bytes used, and cumulative evictions</td></tr>
      <tr><td><code>jmqx_security_auth_success</code> / <code>failure</code> / <code>error</code></td><td>Connection auth successes, denials, and backend errors</td></tr>
      <tr><td><code>jmqx_security_acl_allow</code> / <code>deny</code></td><td>Publish ACL allows and denials</td></tr>
      <tr><td><code>jmqx_cluster_members_active</code></td><td>Cluster members with currently valid leases</td></tr>
      <tr><td><code>jmqx_rules_count</code></td><td>Active SQL rule count</td></tr>
      <tr><td><code>jmqx_node_draining</code></td><td><code>1</code> when draining, <code>0</code> when serving normally</td></tr>
      <tr><td><code>jvm_memory_used_bytes</code> / <code>jvm_gc_pause_seconds_max</code></td><td>JVM heap usage and max ZGC pause duration in seconds</td></tr>
    </tbody>
  </table>
</div>

<h2 id="obs-alerts">Recommended Prometheus Alert Rules (PromQL)</h2>
<div class="code-block">
  <div class="code-head"><span>jmqx-alerts.yml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>groups:
  - name: jmqx-broker
    rules:
      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max &gt; 0.05
        for: 2m
        labels: { severity: warning }
        annotations:
          summary: "JMQX max ZGC pause exceeded 50ms (node={{ $labels.node }})"

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[2m]) &gt; 5
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX external auth source error rate spiking (node={{ $labels.node }})"

      - alert: JmqxClusterMemberDown
        expr: min(jmqx_cluster_members_active) &lt; 3
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX active cluster members dropped below 3"

      - alert: JmqxRetainedEvicting
        expr: rate(jmqx_retained_evicted[5m]) &gt; 10
        for: 5m
        labels: { severity: warning }
        annotations:
          summary: "JMQX Retained store continuously triggering LRU eviction"</code></pre>
</div>

<h2 id="obs-api">Complete REST API v2 Endpoints (Basic Auth)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Method</th><th>Path</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/status</code></td><td>Node ID, role, JDK version, connections/sessions, heap usage, drain state, rule count</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/cluster/members</code></td><td>Active cluster member lease list</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/rules</code></td><td>All rules with match/sink metrics (<code>evaluated/matched/failed/delivered/dropped/deadLetter</code>)</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/rules</code></td><td>Validate SQL, create/update rule, replicate across the cluster, and persist</td></tr>
      <tr><td><span class="method-badge delete">DELETE</span></td><td><code>/api/v2/rules/{id}</code></td><td>Delete rule and release its sink resources (cluster-wide sync)</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/node/drain</code></td><td>Query drain progress and remaining session count</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/node/drain</code></td><td>Start graceful draining at the specified rate</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>GET /api/v2/status Response Example</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>{
  "nodeId": "core-0",
  "nodeRole": "CORE",
  "nodeIp": "10.244.0.12",
  "javaVersion": "25.0.1",
  "activeConnections": 12450,
  "activeSessions": 12450,
  "draining": false,
  "heapUsedBytes": 512000000,
  "heapMaxBytes": 2147483648,
  "ruleCount": 3
}</code></pre>
</div>

<h2 id="obs-console">Embedded Web Admin Console (<code>/admin/</code>)</h2>
<p>Open <code>http://&lt;node&gt;:18081/admin/</code>. Beyond cluster overview, clients, blacklist, Auth/ACL, built-in users, and bridges, the console provides two dedicated operations pages:</p>
<ul>
  <li><strong>SQL Rule Engine</strong>: Visually manage all rules, monitor live <code>eval / match / fail</code> and per-sink <code>delivered / dropped / dlq</code> metrics, and configure <code>republish / webhook / kafka / jdbc / log</code> sinks via dynamic forms.</li>
  <li><strong>Node Ops</strong>: Displays live v2 node status cards, the active cluster member lease table, and a graceful drain control panel with a confirmation modal.</li>
</ul>
`
  },
  {
    id: "failure-drill",
    group: "Deployment, Clustering & Operations",
    title: "Cluster Failure Drills & Troubleshooting Handbook",
    breadcrumb: "Deployment, Clustering & Operations / Failure Drill & FAQ",
    lead: "Four actionable production failure drill SOPs alongside a troubleshooting checklist for common SRE and platform engineering issues.",
    source: "docs/05-cluster-failure-drill.md",
    html: `
<h2 id="drill-sops">4 Standard Failure Drill SOPs</h2>
<h3>Drill 1: Force-Kill the Core Leader (Verify Automatic Failover)</h3>
<ol>
  <li>Prepare a 3 Core + 2 Replicant cluster and record <code>GET /api/v2/cluster/members</code> on each node.</li>
  <li>Force-stop the Core node currently acting as Leader and confirm in the logs that the remaining two elect a new Leader within <code>electionTimeoutMs</code> (default <code>1000ms</code>).</li>
  <li>Continue issuing subscriptions and <code>POST /api/v2/rules</code> on a Replicant to verify writes still commit successfully.</li>
</ol>
<h3>Drill 2: Single Core Offline Restart &amp; Catch-Up</h3>
<p>Restart the stopped Core node and verify that it catches up automatically from cluster state and snapshots, keeping existing rules, retained messages, and persistent sessions consistent.</p>
<h3>Drill 3: Brief Replicant Disconnect &amp; Automatic Recovery</h3>
<p>Block port <code>7800</code> between a Replicant and Core for 5 seconds (less than the default <code>nodeDownCleanupDelayMs=15000</code>). After restoring connectivity, verify that the Replicant reconnects automatically and catches up losslessly from its last synchronized position without rebuilding global routes.</p>
<h3>Drill 4: Graceful Drain Zero-Loss Migration</h3>
<p>Keep 5k MQTT 5.0 connections active under load, invoke <code>POST /api/v2/node/drain</code>, and verify that <code>/readyz</code> switches to <code>503</code> while existing clients migrate smoothly to healthy nodes without a spike in connection errors.</p>

<h2 id="drill-faq">Troubleshooting FAQ</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Symptom</th><th>Cause &amp; Resolution</th></tr></thead>
    <tbody>
      <tr><td>Startup fails with <code>Unable to make field ... ArrayList.elementData accessible</code></td><td>Missing JVM module-open flags. Add <code>--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED</code>.</td></tr>
      <tr><td>Persistent storage throws <code>LOCK: No locks available</code></td><td>Multiple JMQX processes opened the same local data directory. Assign a dedicated data directory or separate Kubernetes PVC to each node (see the storage path setting in your deployment manifest).</td></tr>
      <tr><td>Shared subscription consumers receive no messages</td><td>Check in order: (1) format is <code>$share/{group}/{filter}</code>; (2) topic matches; (3) ACL allows both <code>SUBSCRIBE</code> and <code>PUBLISH</code>; (4) consumer connection is healthy and writable; (5) cluster state partitions have an elected Leader.</td></tr>
      <tr><td>How to verify Linux enabled <code>io_uring</code> / <code>epoll</code></td><td>Check the network transport detection line in the startup logs, or explicitly pass <code>-Djmqx.transport.type=io_uring</code> / <code>epoll</code>.</td></tr>
      <tr><td>Rule update returns HTTP <code>400</code></td><td>The rule SQL validator rejected a syntax error (for example, missing <code>FROM "topicFilter"</code> or an unquoted topic). Fix it per the response <code>message</code>; running rules remain unaffected.</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
