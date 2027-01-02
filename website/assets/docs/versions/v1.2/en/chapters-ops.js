export const OPS_CHAPTERS = [
  {
    id: "deployment",
    group: "Deployment, Clustering & Operations",
    title: "Multi-Node Cluster Deployment & TLS Configuration",
    breadcrumb: "Deployment, Clustering & Operations / Cluster Deployment",
    lead: "Understand how Core and Replicant nodes work together with a visual architecture diagram, then follow the port matrix, launch templates, and TLS guide for a 3 Core + N Replicant cluster.",
    source: "jmqx-app/src/main/resources/config/cluster.yaml",
    html: `
<h2 id="dep-architecture">Cluster Architecture &amp; How It Works (Core + Replicant)</h2>
<p>JMQX separates cluster coordination from client traffic: <strong>Core nodes</strong> act as the reliable brain managing shared state, while <strong>Replicant nodes</strong> handle device connections and live message delivery. Each layer scales independently without turning the core quorum into a traffic bottleneck.</p>

<figure class="doc-diagram">
  <div class="doc-diagram-scroll">
    <svg viewBox="0 0 880 540" role="img" aria-labelledby="jmqx-ops-en-arch-title">
      <title id="jmqx-ops-en-arch-title">JMQX Core and Replicant Cluster Architecture Diagram</title>
      <defs>
        <marker id="ops-en-arrow-sky" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#7dd3fc"/>
        </marker>
        <marker id="ops-en-arrow-cyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#38bdf8"/>
        </marker>
        <marker id="ops-en-arrow-emerald" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#34d399"/>
        </marker>
      </defs>

      <!-- Layer 1: Devices & Clients -->
      <g>
        <rect x="60" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="147.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">Connected Cars</text>
        <text x="147.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="255" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="342.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">Factory &amp; Sensors</text>
        <text x="342.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="450" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="537.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">Smart Home &amp; Energy</text>
        <text x="537.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="645" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="732.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">Mobile &amp; Web Apps</text>
        <text x="732.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">WS / WSS (/mqtt)</text>
      </g>

      <!-- Devices -> Load Balancer -->
      <g stroke="#7dd3fc" stroke-width="1.8" fill="none" marker-end="url(#ops-en-arrow-sky)">
        <path d="M147.5 66 L245 108"/>
        <path d="M342.5 66 L375 108"/>
        <path d="M537.5 66 L505 108"/>
        <path d="M732.5 66 L635 108"/>
      </g>

      <!-- Layer 2: L4 Load Balancer -->
      <rect x="130" y="110" width="620" height="48" rx="12" fill="#13223b" stroke="#7dd3fc" stroke-width="1.6"/>
      <text x="440" y="131" text-anchor="middle" fill="#f8fafc" font-size="13.5" font-weight="700">L4 Load Balancer (HAProxy / Nginx / Cloud NLB / K8s Service)</text>
      <text x="440" y="148" text-anchor="middle" fill="#7dd3fc" font-size="11">Entry Ports: MQTT 1883 · MQTTS 8883 · WS 8083 · WSS 8084</text>

      <!-- Load Balancer -> Replicant Nodes -->
      <g stroke="#7dd3fc" stroke-width="1.9" fill="none" marker-end="url(#ops-en-arrow-sky)">
        <path d="M270 158 L170 218"/>
        <path d="M440 158 L440 218"/>
        <path d="M610 158 L710 218"/>
      </g>

      <!-- Layer 3: Replicant Layer -->
      <rect x="36" y="184" width="808" height="132" rx="16" fill="rgba(56,189,248,0.06)" stroke="rgba(56,189,248,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="206" fill="#38bdf8" font-size="12" font-weight="700">Replicant Layer (Elastic Connection Workers · Scale Out / In on Demand)</text>

      <g>
        <rect x="72" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="170" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-1</text>
        <text x="170" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">Client Connections · Local Route Copy</text>
        <text x="170" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>

        <rect x="342" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="440" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-2</text>
        <text x="440" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">Client Connections · Local Route Copy</text>
        <text x="440" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>

        <rect x="612" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="710" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-N</text>
        <text x="710" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">Client Connections · Local Route Copy</text>
        <text x="710" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">Add / Drain &amp; Remove Anytime</text>
      </g>

      <!-- Direct message forwarding between Replicants (7900) -->
      <g stroke="#38bdf8" stroke-width="2.2" fill="none" marker-start="url(#ops-en-arrow-cyan)" marker-end="url(#ops-en-arrow-cyan)">
        <line x1="274" y1="254" x2="336" y2="254"/>
        <line x1="544" y1="254" x2="606" y2="254"/>
      </g>
      <text x="305" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="575" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="440" y="306" text-anchor="middle" fill="#7dd3fc" font-size="11" font-weight="600">Port 7900 · Direct message forwarding (bypasses Core)</text>

      <!-- Sync arrows between Replicant Layer and Core Layer (7800) -->
      <g stroke="#34d399" stroke-width="1.9" stroke-dasharray="5 4" fill="none" marker-start="url(#ops-en-arrow-emerald)" marker-end="url(#ops-en-arrow-emerald)">
        <line x1="170" y1="322" x2="170" y2="360"/>
        <line x1="440" y1="322" x2="440" y2="360"/>
        <line x1="710" y1="322" x2="710" y2="360"/>
      </g>
      <rect x="260" y="328" width="360" height="24" rx="12" fill="#0b1220" stroke="rgba(52,211,153,0.6)"/>
      <text x="440" y="344" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="700">Port 7800 · Sync routes, SQL rules &amp; session ownership</text>

      <!-- Layer 4: Core Layer -->
      <rect x="36" y="366" width="808" height="132" rx="16" fill="rgba(0,214,143,0.06)" stroke="rgba(0,214,143,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="388" fill="#34d399" font-size="12" font-weight="700">Core Layer (Cluster Brain · 3 or 5 Node HA Quorum)</text>

      <g>
        <rect x="72" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="#00d68f" stroke-width="2"/>
        <text x="170" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-1 (Leader)</text>
        <text x="170" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">Config · Rules · Blacklist</text>
        <text x="170" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800 (Internal Only)</text>

        <rect x="342" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="440" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-2 (Follower)</text>
        <text x="440" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">State Replica · Quorum Voting</text>
        <text x="440" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800 (Internal Only)</text>

        <rect x="612" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="710" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-3 (Follower)</text>
        <text x="710" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">State Replica · Quorum Voting</text>
        <text x="710" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800 (Internal Only)</text>
      </g>

      <!-- Core consensus arrows (17800) -->
      <g stroke="#34d399" stroke-width="2" fill="none" marker-start="url(#ops-en-arrow-emerald)" marker-end="url(#ops-en-arrow-emerald)">
        <line x1="274" y1="436" x2="336" y2="436"/>
        <line x1="544" y1="436" x2="606" y2="436"/>
      </g>
      <text x="305" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="575" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="440" y="488" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="600">Port 17800 · Consensus &amp; auto-failover (tolerates 1 failure with 3 nodes)</text>

      <!-- Legend -->
      <g font-size="11" fill="#cbd5e1">
        <line x1="90" y1="521" x2="122" y2="521" stroke="#7dd3fc" stroke-width="2.2"/>
        <text x="130" y="525">Client MQTT traffic (1883/8883/8083/8084)</text>

        <line x1="398" y1="521" x2="430" y2="521" stroke="#38bdf8" stroke-width="2.2"/>
        <text x="438" y="525">Direct forwarding (7900)</text>

        <line x1="600" y1="521" x2="632" y2="521" stroke="#34d399" stroke-width="2.2" stroke-dasharray="5 4"/>
        <text x="640" y="525">Metadata sync &amp; consensus (7800/17800)</text>
      </g>
    </svg>
  </div>
  <figcaption>Recommended 3 Core + N Replicant production topology: payload traffic flows directly between Replicants while Core nodes only coordinate low-volume control state.</figcaption>
</figure>

<div class="role-compare-grid">
  <div class="role-card is-core">
    <div class="role-card-head">
      <h3>Core Nodes</h3>
      <span class="role-badge">Cluster Brain · State</span>
    </div>
    <p>Fixed small count (<strong>3</strong> or <strong>5</strong> nodes recommended) responsible for cluster-wide consistency and high availability:</p>
    <ul>
      <li>Maintain the global routing table (which node holds subscribers for each topic).</li>
      <li>Track session ownership so duplicate Client IDs automatically kick older sessions cluster-wide.</li>
      <li>Replicate SQL rules, blacklists, retained messages, and active cluster membership.</li>
      <li>Elect a new leader automatically if a node fails (tolerates 1 down of 3, or 2 down of 5).</li>
    </ul>
  </div>

  <div class="role-card is-replicant">
    <div class="role-card-head">
      <h3>Replicant Nodes</h3>
      <span class="role-badge">Elastic Workers · Traffic</span>
    </div>
    <p>Variable count (<strong>N</strong> nodes) sized to match your device fleet and message throughput:</p>
    <ul>
      <li>Accept MQTT, MQTTS, WebSocket, and WSS connections behind a Layer-4 load balancer.</li>
      <li>Keep a fast read-only local copy of global routing state for instant publish lookups.</li>
      <li>Forward cross-node messages <strong>directly</strong> to target Replicants on port <code>7900</code>, bypassing Core.</li>
      <li>Carry zero consensus overhead—scale out or drain/remove nodes freely (or via Kubernetes HPA).</li>
    </ul>
  </div>
</div>

<h2 id="dep-message-flow">How Cross-Node Messaging Works</h2>
<p>Suppose <strong>Device A</strong> connects to <code>Replicant-1</code> and publishes to <code>factory/line1/temp</code>, while <strong>Device B</strong> connects to <code>Replicant-2</code> and subscribes to that topic. Delivery takes four simple steps:</p>
<ol>
  <li><strong>Subscribe &amp; Sync</strong>: Device B subscribes on <code>Replicant-2</code> → <code>Replicant-2</code> notifies <code>Core</code> on port <code>7800</code> → <code>Core</code> replicates the update across the quorum (<code>17800</code>) and pushes it to <code>Replicant-1</code> and other nodes (<code>7800</code>).</li>
  <li><strong>Publish</strong>: Device A sends the message to <code>Replicant-1</code> over port <code>1883 / 8883</code>.</li>
  <li><strong>Local Route Lookup</strong>: <code>Replicant-1</code> checks its local routing copy (no round-trip to Core) and sees a subscriber on <code>Replicant-2</code>.</li>
  <li><strong>Direct Delivery</strong>: <code>Replicant-1</code> forwards the message <strong>directly</strong> to <code>Replicant-2</code> via port <code>7900</code>, and <code>Replicant-2</code> delivers it to Device B. (Subscribers on the same node receive it immediately in memory.)</li>
</ol>
<div class="callout note">
  <strong class="callout-title">Why Core + Replicant Scales So Cleanly</strong>
  <p>Growing from 2 to 20 Replicant nodes keeps the Core quorum at just 3 nodes—consensus overhead does not grow with your message rate. A Replicant failure or rolling restart never threatens cluster quorum; once removed from the load balancer, clients simply reconnect to healthy workers.</p>
</div>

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
<h2 id="k8s-helm">Helm Chart Install (Recommended)</h2>
<p>The official chart in <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx" target="_blank" rel="noreferrer noopener">deploy/helm/jmqx ↗</a> is published as an OCI artifact to GHCR on every release. It deploys the Core StatefulSet, Replicant Deployment, Headless/MQTT/Admin Services, non-root security context (<code>fsGroup: 1000</code>, <code>RuntimeDefault</code> seccomp), and optional Secret, HPA, PDB, and Prometheus <code>ServiceMonitor</code>.</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Install from GHCR OCI
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \\
  -n jmqx --create-namespace \\
  --set pdb.enabled=true \\
  --set serviceMonitor.enabled=true \\
  --set replicant.autoscaling.enabled=true

# Access the admin console safely (ClusterIP by default)
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# Upgrade or roll back
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx -f my-values.yaml
helm rollback jmqx 1 -n jmqx</code></pre>
</div>

<h3>Key <code>values.yaml</code> Parameters</h3>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Parameter</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>image.repository</code> / <code>tag</code></td><td><code>ghcr.io/lcwseven/jmqx</code> / chart version</td><td>Container image repository and tag override</td></tr>
      <tr><td><code>jvm.heap</code> / <code>extraOpts</code></td><td><code>2g</code> / empty</td><td>JVM heap size (ZGC + Compact Object Headers enabled by default)</td></tr>
      <tr><td><code>admin.username</code> / <code>password</code> / <code>existingSecret</code></td><td><code>admin</code> / empty / empty</td><td>Console credentials (generates random password on first start if unset)</td></tr>
      <tr><td><code>core.replicas</code> / <code>routeShards</code> / <code>sessionShards</code></td><td><code>3</code> / <code>4</code> / <code>4</code></td><td>Core StatefulSet replicas and Multi-Raft partition counts</td></tr>
      <tr><td><code>core.durability</code> / <code>persistence.size</code></td><td><code>balanced</code> / <code>50Gi</code></td><td>Core local storage durability policy and PVC size</td></tr>
      <tr><td><code>replicant.enabled</code> / <code>replicas</code> / <code>durability</code></td><td><code>true</code> / <code>2</code> / <code>memory_first</code></td><td>Stateless access layer replicas and durability mode</td></tr>
      <tr><td><code>replicant.autoscaling.*</code></td><td><code>enabled: false</code> (<code>2–20</code>, CPU <code>70%</code>)</td><td>HorizontalPodAutoscaler configuration for Replicant nodes</td></tr>
      <tr><td><code>mqttService.type</code></td><td><code>LoadBalancer</code></td><td>Service type exposing MQTT/MQTTS/WS/WSS ports (<code>1883/8883/8083/8084</code>)</td></tr>
      <tr><td><code>pdb.enabled</code></td><td><code>false</code></td><td>Enable PodDisruptionBudget (<code>coreMinAvailable: 2</code>, <code>replicantMinAvailable: 1</code>)</td></tr>
      <tr><td><code>serviceMonitor.enabled</code></td><td><code>false</code></td><td>Create Prometheus Operator <code>ServiceMonitor</code> (interval <code>15s</code>)</td></tr>
    </tbody>
  </table>
</div>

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
  <pre><code># ADMIN_PASSWORD is the admin password: generated on first start and printed in the log, or set via -Djmqx.admin.auth.password
curl -u admin:\$ADMIN_PASSWORD -X POST http://127.0.0.1:18081/api/v2/node/drain \\
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v2/node/drain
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
      <tr><td><code>jmqx_cluster_forward_dispatched</code> / <code>jmqx_cluster_forward_dropped</code> / <code>jmqx_cluster_forward_queue_size</code></td><td>Cross-node async forwarding dispatched count, dropped count, and current queue backlog</td></tr>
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

<h2 id="obs-api">Complete REST API v2 Endpoints (Basic Auth or Bearer Token)</h2>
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
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces</code></td><td>List all active and completed log trace rules</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces</code></td><td>Create a trace rule (<code>type</code>: <code>clientid</code> / <code>topic</code> / <code>ip</code>, <code>durationMinutes</code>, <code>payloadFormat</code>)</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces/{name}</code></td><td>Get summary status for a trace rule</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces/{name}/logs</code></td><td>Query captured trace events (supports <code>search</code>, <code>event</code>, <code>limit</code>)</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces/{name}/stop</code></td><td>Stop an active trace rule</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces/{name}/clear</code></td><td>Clear buffered logs for a trace rule</td></tr>
      <tr><td><span class="method-badge delete">DELETE</span></td><td><code>/api/v2/traces/{name}</code></td><td>Delete a trace rule and its buffered events</td></tr>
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
  "ruleCount": 3,
  "activeTraces": 1
}</code></pre>
</div>

<h2 id="obs-trace">Real-Time Log Tracing (<code>/api/v2/traces</code>)</h2>
<p>Debug misbehaving devices or topic routing without raising global log levels. Trace rules match by <code>clientid</code>, <code>topic</code>, or <code>ip</code> for a bounded duration (default 30 minutes, max 7 days) and capture payloads as <code>text</code> or <code>hex</code>:</p>
<div class="code-block">
  <div class="code-head"><span>Create &amp; query a trace rule</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Start tracing a specific client for 15 minutes
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces \\
  -H 'Content-Type: application/json' \\
  -d '{"name":"debug-dev-01","type":"clientid","filter":"dev-01","durationMinutes":15,"payloadFormat":"text"}'

# 2. Fetch recent matching events
curl -u admin:"$ADMIN_PASSWORD" "http://127.0.0.1:18081/api/v2/traces/debug-dev-01/logs?limit=100"

# 3. Stop and remove when done
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces/debug-dev-01/stop
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/traces/debug-dev-01</code></pre>
</div>

<h2 id="obs-console">Embedded Web Admin Console (<code>/admin/</code>)</h2>
<p>The full REST API v2 contract is published in <a href="https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml" target="_blank" rel="noreferrer noopener">docs/openapi.yaml (OpenAPI 3.0.3) ↗</a>.</p>
<p>Open <code>http://&lt;node&gt;:18081/admin/</code>. Beyond cluster overview, clients, blacklist, Auth/ACL, built-in users, and bridges, the console provides three dedicated operations pages:</p>
<ul>
  <li><strong>SQL Rule Engine</strong>: Visually manage all rules, monitor live <code>eval / match / fail</code> and per-sink <code>delivered / dropped / dlq</code> metrics, and configure <code>republish / webhook / kafka / jdbc / log</code> (and custom SPI) sinks via dynamic forms.</li>
  <li><strong>Log Tracing</strong>: Create temporary traces by Client ID, Topic, or IP, filter captured MQTT events in real time, and clear or delete trace rules.</li>
  <li><strong>Node Ops</strong>: Displays live node status cards, the active cluster member lease table, and a graceful drain control panel with a confirmation modal.</li>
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
