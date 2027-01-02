export const START_CHAPTERS = [
  {
    id: "download",
    group: "Getting Started",
    title: "Download JMQX",
    breadcrumb: "Getting Started / Download",
    lead: "Get JMQX via pre-built GitHub Release archives, Docker images, source builds (JDK 25 + Maven), or Kubernetes deployment manifests.",
    html: `
<h2 id="dl-download">Download the Latest Release</h2>
<div class="dl-panel">
  <div class="dl-file">
    <span class="dl-version">v1.1.0</span>
    <code>jmqx-v1.1.0.tar.gz</code>
    <span class="dl-meta">about 87 MB · released 2027-01-02 · needs JDK 25+ to run the JAR, or use the Docker option below</span>
  </div>
  <div class="dl-actions">
    <a class="btn btn-emerald" href="https://github.com/lcwSeven/jmqx/releases/download/v1.1.0/jmqx-v1.1.0.tar.gz"><svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v12m0 0 5-5m-5 5-5-5M4 21h16"/></svg>Download jmqx-v1.1.0.tar.gz</a>
    <a class="btn btn-secondary" href="https://github.com/lcwSeven/jmqx/releases/tag/v1.1.0" target="_blank" rel="noreferrer noopener">v1.1.0 release page ↗</a>
    <a class="btn btn-secondary" href="https://github.com/lcwSeven/jmqx/releases" target="_blank" rel="noreferrer noopener">All releases (GitHub Releases) ↗</a>
  </div>
  <p class="dl-sha">SHA-256: <code>cf799208d24f556c648262e9fa29e4471f38b7f2e5b8b13942f35e36bfb6b207</code> (<a href="https://github.com/lcwSeven/jmqx/releases/download/v1.1.0/SHA256SUMS.txt" target="_blank" rel="noreferrer noopener">SHA256SUMS.txt ↗</a>)</p>
</div>
<p>Release archives are built and published to GitHub by the repository's automated release pipeline: whenever a <code>v*</code> tag (such as <code>v1.1.0</code>) is pushed, GitHub Actions runs the tests, packages the archive and uploads it together with its checksum file. If the newest version has not been published yet, use the Docker or source build options below.</p>

<h2 id="dl-matrix">Version &amp; Platform Support</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Item</th><th>Supported</th><th>Notes</th></tr></thead>
    <tbody>
      <tr><td>Current Version</td><td><code>1.1.0</code></td><td>Protocol conformance, reliability and console security hardening (Java 25 LTS / Netty 4.2.22); previous release <code>1.0.0</code></td></tr>
      <tr><td>Release Archive</td><td><code>jmqx-v1.1.0.tar.gz</code> (about 87 MB)</td><td>Executable <code>jmqx-app.jar</code>, default configuration templates, deployment manifests and README; ships with <code>SHA256SUMS.txt</code></td></tr>
      <tr><td>Operating Systems</td><td>Linux (<code>x86_64</code> / <code>arm64</code>), macOS (<code>arm64</code> / <code>x86_64</code>), Windows (<code>x86_64</code>)</td><td>Native networking enabled automatically (<code>io_uring</code> / Epoll on Linux, KQueue on macOS). The archive carries native libraries for glibc Linux only: <strong>Alpine (musl) is not supported</strong></td></tr>
      <tr><td>Runtime Requirement</td><td>OpenJDK / Temurin <strong>25 LTS</strong> or Docker 24+</td><td>Install Java 25 to run the JAR directly; no local JDK needed with Docker</td></tr>
      <tr><td>Kubernetes</td><td>1.24+ (StatefulSet &amp; HPA)</td><td>Ready-to-use manifests included under <code>deploy/k8s/</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="dl-whats-new">What's New in 1.1.0</h2>
<div class="callout note">
  <strong class="callout-title">v1.1.0 · 2027-01-02</strong>
  <p>This release is about <strong>protocol conformance, reliability and console security</strong>. The full list is in the <a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md" target="_blank" rel="noreferrer noopener">Changelog (English) ↗</a> / <a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md" target="_blank" rel="noreferrer noopener">更新日志（中文）↗</a>, and the published notes are on the <a href="https://github.com/lcwSeven/jmqx/releases/tag/v1.1.0" target="_blank" rel="noreferrer noopener">v1.1.0 release page ↗</a>. The highlights:</p>
  <ul>
    <li><strong>Stability</strong>: fixed the JVM crash on shutdown under traffic (network endpoints stop before storage is released); session takeover is serialized, so the displaced connection no longer deletes the new session or publishes the will twice; async persistence keeps per-client order and QoS 1/2 inflight and offline messages no longer vanish or "come back".</li>
    <li><strong>MQTT 5 conformance</strong>: DISCONNECT <code>0x8E</code> to the client being taken over; Receive Maximum honoured on session resume; UNSUBACK reason codes; RETAIN flag kept on retained replay; topic filters validated per spec; inbound QoS 2 and offline messages carry MQTT 5 properties and message expiry.</li>
    <li><strong>Clustering</strong>: backpressure towards peers that stop reading; fixed per-topic reordering when a stripe opened a second connection; empty Raft snapshots (which truncated the log and lost metadata) are refused.</li>
    <li><strong>Admin console</strong>: login issues session tokens (the browser no longer stores the password), failed-login lockout, CSRF guard, static path hardening, optional TLS; loopback by default with a generated first-start password.</li>
    <li><strong>Authentication</strong>: passwords in JDBC / Redis tables may be pbkdf2 / salted sha256 / bcrypt hashes, all compared in constant time; the auth cache is keyed by the full credentials.</li>
    <li><strong>Packaging</strong>: fat jar down from 146 MB to 87 MB; the Docker image runs as an unprivileged user and ships a health check.</li>
  </ul>
  <p><strong>Upgrading from 1.0.0</strong>: the console bind address, password generation, the <code>publish.noLocalEnabled</code> default, 3.1.1 persistent session expiry, <code>$SYS</code> wildcard matching and Docker data-directory ownership all changed. Read the upgrade notes at the top of the <a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md" target="_blank" rel="noreferrer noopener">Changelog</a> first.</p>
</div>

<h2 id="dl-releases">Pre-built Packages (GitHub Releases)</h2>
<p>Get the release archive (<code>jmqx-v1.1.0.tar.gz</code>) and checksum file (<code>SHA256SUMS.txt</code>) through the download buttons at the top of this page or from <a href="https://github.com/lcwSeven/jmqx/releases" target="_blank" rel="noreferrer noopener">GitHub Releases ↗</a>, then verify and start:</p>
<div class="code-block">
  <div class="code-head"><span>Download, verify &amp; run (Linux / macOS)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Download archive and checksum (replace TAG with the latest release)
TAG=v1.1.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/\${TAG}/jmqx-\${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/\${TAG}/SHA256SUMS.txt"

# 2. Verify integrity and extract
sha256sum -c SHA256SUMS.txt   # On macOS: shasum -a 256 -c SHA256SUMS.txt
tar -xzf "jmqx-\${TAG}.tar.gz" &amp;&amp; cd "jmqx-\${TAG}"

# 3. Start JMQX (includes web console at :18081/admin/)
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -jar jmqx-app.jar</code></pre>
</div>
<p>Each archive includes <code>jmqx-app.jar</code> (executable server), <code>config/</code> (default YAML configuration templates), <code>deploy/</code> (Kubernetes and monitoring manifests), <code>README.md</code>, and <code>LICENSE</code>. On first start a random admin password is generated and printed once in the log at WARN level.</p>

<h2 id="dl-docker">Docker &amp; Docker Compose</h2>
<p>Skip local JDK/Maven setup by building and running directly from the repository <code>Dockerfile</code>:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git &amp;&amp; cd jmqx
docker build -t jmqx:1.1.0 .
docker run --rm -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -v jmqx-data:/opt/jmqx/data jmqx:1.1.0</code></pre>
</div>
<div class="callout note">
  <strong class="callout-title">The image runs as an unprivileged user</strong>
  <p>The process in the container runs as <code>jmqx</code> (uid 1000) and the image ships a <code>HEALTHCHECK</code> against <code>/healthz</code>. A <strong>named volume</strong> as above gets the right ownership automatically; if you bind-mount a host directory (<code>-v $(pwd)/data:/opt/jmqx/data</code>), run <code>mkdir -p data &amp;&amp; sudo chown -R 1000:1000 data</code> first.</p>
</div>

<h2 id="dl-source">Build from Source (JDK 25 + Maven)</h2>
<p>To customize JMQX or try the latest <code>master</code> branch, package the standalone JAR locally:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git &amp;&amp; cd jmqx
mvn -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar</code></pre>
</div>

<h2 id="dl-k8s">Kubernetes &amp; Monitoring Pack</h2>
<p>Deploy directly to Kubernetes using <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s" target="_blank" rel="noreferrer noopener">deploy/k8s/ ↗</a> and <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/monitoring" target="_blank" rel="noreferrer noopener">deploy/monitoring/ ↗</a>:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml</code></pre>
</div>
<p>Once downloaded, continue to <a href="#quickstart">Installation &amp; Quick Start →</a> to verify health probes and connect your first MQTT client.</p>
`
  },
  {
    id: "quickstart",
    group: "Getting Started",
    title: "Installation & Quick Start",
    breadcrumb: "Getting Started / Quick Start",
    lead: "This section covers JMQX system requirements, default ports, four startup options (Docker, Docker Compose, Fat JAR, and dev mode), and a post-startup checklist for health probes and the admin console.",
    html: `
<h2 id="qs-requirements">System Requirements &amp; Default Ports</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Item</th><th>Requirement / Recommended</th><th>Notes</th></tr></thead>
    <tbody>
      <tr><td>Java runtime</td><td><strong>Java 25+ LTS</strong></td><td>Not required on the host when running with Docker</td></tr>
      <tr><td>Container runtime</td><td>Docker 24+ / Compose v2</td><td>Recommended for quick evaluation and containerized deployments</td></tr>
      <tr><td>Build tool</td><td>Maven 3.9+</td><td>Required only when building from source</td></tr>
      <tr><td>Operating system</td><td>Linux / macOS / Windows</td><td>Linux (x86_64 or arm64) is recommended for production</td></tr>
      <tr><td>Memory &amp; disk</td><td>2 GB+ RAM / local SSD</td><td>For concurrent connections, persistent sessions, and offline messages</td></tr>
    </tbody>
  </table>
</div>

<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Port</th><th>Protocol / Purpose</th><th>Default State</th><th>Notes</th></tr></thead>
    <tbody>
      <tr><td><code>1883</code></td><td>MQTT over TCP</td><td>Enabled</td><td>Supports MQTT 3.1.1 and 5.0</td></tr>
      <tr><td><code>8883</code></td><td>MQTTS (TLS)</td><td>Disabled</td><td>Enable by configuring TLS certificate and private key</td></tr>
      <tr><td><code>8083</code></td><td>WebSocket</td><td>Enabled</td><td>Default path is <code>/mqtt</code></td></tr>
      <tr><td><code>8084</code></td><td>WSS (TLS)</td><td>Disabled</td><td>Default path is <code>/mqtt</code>; shares TLS certificates with MQTTS</td></tr>
      <tr><td><code>18081</code></td><td>Admin Console &amp; HTTP API</td><td>Enabled</td><td>Web console, REST API v2, health probes, and Prometheus <code>/metrics</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="qs-docker">Option 1: One-Command Docker Launch</h2>
<p>The root <code>Dockerfile</code> uses a multi-stage build (based on Eclipse Temurin 25) with low-pause garbage collection and compact object headers configured by default:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git
cd jmqx
docker build -t jmqx:1.1.0 .

docker run --rm --name jmqx \\
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -e JMQX_JAVA_OPTS="-Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.broker.host=0.0.0.0 -Djmqx.admin.panel.host=0.0.0.0" \\
  -v jmqx-data:/opt/jmqx/data \\
  jmqx:1.1.0</code></pre>
</div>
<p>The console binds the loopback address by default, so inside a container set <code>-Djmqx.admin.panel.host=0.0.0.0</code> explicitly as above (the image's default <code>JMQX_JAVA_OPTS</code> already includes it; keep it when you override the variable).</p>

<h2 id="qs-compose">Option 2: Standalone Persistent Docker Compose Deployment</h2>
<p>To mount an external <code>rules.yaml</code> and persist local data, use the following <code>docker-compose.yml</code> (the image ships its own <code>HEALTHCHECK</code>; it runs as uid 1000, so run <code>mkdir -p data &amp;&amp; sudo chown -R 1000:1000 data</code> before bind-mounting a host directory):</p>
<div class="code-block">
  <div class="code-head"><span>docker-compose.yml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>services:
  jmqx:
    image: jmqx:1.1.0
    container_name: jmqx-node-1
    restart: unless-stopped
    ports:
      - "1883:1883"
      - "8883:8883"
      - "8083:8083"
      - "18081:18081"
    environment:
      JMQX_JAVA_OPTS: >-
        -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders
        --add-opens=java.base/java.util=ALL-UNNAMED
        --add-opens=java.base/java.lang=ALL-UNNAMED
        -Djmqx.broker.host=0.0.0.0
        -Djmqx.admin.panel.host=0.0.0.0
        -Djmqx.storage.durability=balanced
        -Djmqx.rules.file=/opt/jmqx/rules.yaml
    volumes:
      - ./data:/opt/jmqx/data          # must be writable by uid 1000
      - ./rules.yaml:/opt/jmqx/rules.yaml:ro</code></pre>
</div>

<h2 id="qs-jar">Option 3: Build &amp; Run the Fat JAR with JDK 25</h2>
<p>By default, persistent sessions, offline messages, retained messages, and rules are stored locally under <code>data/</code>—no external database is required:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Compile and run unit tests
mvn -B clean test

# 2. Package the executable Fat JAR (written to jmqx-app/target/jmqx-app.jar)
mvn -B -pl jmqx-app -am -DskipTests package

# 3. Start with recommended JVM flags
java \\
  -Xms2g -Xmx2g \\
  -XX:+UseZGC \\
  -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.broker.host=0.0.0.0 \\
  -Djmqx.storage.durability=balanced \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>

<h2 id="qs-dev">Option 4: Quick Start in Development Mode</h2>
<p>The repository already sets the required JDK module flags in <code>.mvn/jvm.config</code>. For local debugging, run:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>mvn -pl jmqx-app -am exec:java</code></pre>
</div>

<h2 id="qs-verify">Startup Checklist &amp; Health Probes</h2>
<p>Once startup completes (typically under 1 second), confirm the following log lines and HTTP endpoints:</p>
<ol>
  <li><code>JMQX started on ...:1883</code> — the MQTT listener is ready.</li>
  <li><code>[ADMIN-PANEL] started at http://127.0.0.1:18081/admin/</code> — the admin console, API v2, and monitoring endpoints are ready.</li>
  <li>Verify runtime health with the unauthenticated probes and Prometheus metrics endpoint:</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>curl -i http://127.0.0.1:18081/healthz
# HTTP/1.1 200 OK -> {"status":"UP"}

curl -i http://127.0.0.1:18081/readyz
# HTTP/1.1 200 OK -> {"status":"READY"}

curl -s http://127.0.0.1:18081/metrics | grep -E '^(jmqx_|jvm_gc_pause_seconds_max)' | head -n 20</code></pre>
</div>
<div class="callout tip">
  <strong class="callout-title">Admin Console Entry Point</strong>
  <p>Open <code>http://127.0.0.1:18081/admin/</code> in your browser to inspect the cluster overview, connected clients, blacklist, Auth/ACL, bridges, <strong>SQL Rule Engine</strong>, and <strong>Node Operations</strong> pages. The admin account is <code>admin</code>; its password is <strong>generated on first start</strong> and printed once in the log at WARN level (add <code>-Djmqx.admin.auth.password=...</code> to the start command to choose your own; it only applies on first start). After login the browser keeps a session token, never the password. In production change the password in the console and consider enabling HTTPS via <code>jmqx.admin.panel.tls.enabled</code>.</p>
</div>
`
  },
  {
    id: "connect-clients",
    group: "Getting Started",
    title: "Connecting Clients & SDK Examples",
    breadcrumb: "Getting Started / Connect Clients",
    lead: "Verify TCP and WebSocket connectivity and explore MQTT 5.0 features using Mosquitto CLI, Java Eclipse Paho MQTTv5, Python paho-mqtt v2, and browser/Node.js MQTT.js.",
    html: `
<h2 id="sdk-ports">Default Listener Endpoints</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Protocol</th><th>Default Address</th><th>Default State</th><th>Notes</th></tr></thead>
    <tbody>
      <tr><td>MQTT over TCP</td><td><code>tcp://127.0.0.1:1883</code></td><td>Enabled</td><td>Supports MQTT 3.1.1 and 5.0</td></tr>
      <tr><td>MQTTS (TLS)</td><td><code>ssl://127.0.0.1:8883</code></td><td>Disabled</td><td>Requires PEM certificate and private key configuration</td></tr>
      <tr><td>WebSocket</td><td><code>ws://127.0.0.1:8083/mqtt</code></td><td>Enabled</td><td>Default handshake path is <code>/mqtt</code></td></tr>
      <tr><td>WSS (TLS)</td><td><code>wss://127.0.0.1:8084/mqtt</code></td><td>Disabled</td><td>Shares the same TLS certificate configuration as MQTTS</td></tr>
    </tbody>
  </table>
</div>

<h2 id="sdk-cli">Mosquitto CLI (MQTT 5.0)</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Terminal 1: Subscribe with an MQTT 5.0 persistent session (session-expiry=3600s)
mosquitto_sub -h 127.0.0.1 -p 1883 -i sub-01 -V mqttv5 -c \\
  -D connect session-expiry-interval 3600 \\
  -t 'sensors/+/data' -q 1 -v

# Terminal 2: Publish JSON with Message Expiry Interval and User Properties
mosquitto_pub -h 127.0.0.1 -p 1883 -i pub-01 -V mqttv5 \\
  -t 'sensors/room1/data' -q 1 \\
  -D publish message-expiry-interval 60 \\
  -D publish user-property region cn-east \\
  -m '{"temp":84.2,"unit":"c"}'

# Verify shared subscriptions (start two consumers to observe load balancing)
mosquitto_sub -h 127.0.0.1 -p 1883 -t '$share/workers/sensors/+/data' -v</code></pre>
</div>

<h2 id="sdk-java">Java (Eclipse Paho MQTTv5)</h2>
<p>Demonstrates persistent sessions, Topic Alias, User Properties, and flow control (Receive Maximum):</p>
<div class="code-block">
  <div class="code-head"><span>Mqtt5QuickStart.java</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>import org.eclipse.paho.mqttv5.client.MqttClient;
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions;
import org.eclipse.paho.mqttv5.common.MqttMessage;
import org.eclipse.paho.mqttv5.common.packet.MqttProperties;
import org.eclipse.paho.mqttv5.common.packet.UserProperty;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class Mqtt5QuickStart {
    public static void main(String[] args) throws Exception {
        MqttClient client = new MqttClient("tcp://127.0.0.1:1883", "java-dev-01");
        MqttConnectionOptions opts = new MqttConnectionOptions();
        opts.setCleanStart(false);
        opts.setSessionExpiryInterval(3600L);
        opts.setReceiveMaximum(64);
        opts.setKeepAliveInterval(30);
        opts.setUserName("device-01");
        opts.setPassword("secret".getBytes(StandardCharsets.UTF_8));

        client.connect(opts);
        client.subscribe("sensors/+/data", 1);

        MqttMessage msg = new MqttMessage("{\\"temp\\":82.5}".getBytes(StandardCharsets.UTF_8));
        msg.setQos(1);
        MqttProperties props = new MqttProperties();
        props.setMessageExpiryInterval(120L);
        props.setTopicAlias(1);
        props.setUserProperties(List.of(new UserProperty("source", "gateway-a")));
        msg.setProperties(props);

        client.publish("sensors/gw-a/data", msg);
        client.disconnect();
        client.close();
    }
}</code></pre>
</div>

<h2 id="sdk-python">Python (paho-mqtt v2)</h2>
<div class="code-block">
  <div class="code-head"><span>mqtt5_demo.py</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>import json
import paho.mqtt.client as mqtt
from paho.mqtt.properties import Properties
from paho.mqtt.packettypes import PacketTypes

client = mqtt.Client(
    callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
    client_id="py-sensor-01",
    protocol=mqtt.MQTTv5,
)

def on_message(client, userdata, msg):
    print(f"[{msg.topic}] qos={msg.qos} payload={msg.payload.decode()}")

client.on_message = on_message
connect_props = Properties(PacketTypes.CONNECT)
connect_props.SessionExpiryInterval = 1800
client.connect("127.0.0.1", 1883, keepalive=60, clean_start=False, properties=connect_props)
client.subscribe("sensors/+/data", qos=1)
client.loop_start()

pub_props = Properties(PacketTypes.PUBLISH)
pub_props.ContentType = "application/json"
client.publish("sensors/lab/data", json.dumps({"temp": 88.1}), qos=1, properties=pub_props)
input("Press Enter to exit...\\n")
client.loop_stop()
client.disconnect()</code></pre>
</div>

<h2 id="sdk-js">JavaScript (MQTT.js over WebSocket)</h2>
<p>Browser clients and the built-in real-time monitor in the admin console both connect via <code>ws://&lt;host&gt;:8083/mqtt</code>:</p>
<div class="code-block">
  <div class="code-head"><span>ws-demo.js</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>import mqtt from "mqtt";

const client = mqtt.connect("ws://127.0.0.1:8083/mqtt", {
  protocolVersion: 5,
  clientId: "web-dashboard-01",
  clean: true,
  keepalive: 30,
  properties: {
    sessionExpiryInterval: 300,
    receiveMaximum: 32
  }
});

client.on("connect", (connack) => {
  console.log("connected, sessionPresent=", connack.sessionPresent);
  client.subscribe("alerts/#", { qos: 1, nl: true });
});

client.on("message", (topic, payload, packet) => {
  console.log(topic, payload.toString(), packet.properties?.userProperties);
});</code></pre>
</div>
`
  },
  {
    id: "architecture",
    group: "Getting Started",
    title: "Core Concepts & System Architecture",
    breadcrumb: "Getting Started / Architecture",
    lead: "JMQX uses a distributed architecture that separates cluster state coordination (Core nodes) from client connection handling (Replicant nodes), with built-in local persistence and an SQL rule engine.",
    html: `
<h2 id="arch-adr">Architecture Overview &amp; Design Principles</h2>
<p>Designed for IoT developers, architects, and operations teams, JMQX prioritizes straightforward deployment, predictable low-latency messaging, and elastic horizontal scaling:</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Design Principle</th><th>What It Means for You</th></tr></thead>
    <tbody>
      <tr><td><strong>Separated Control &amp; Access Planes</strong></td><td>Cluster coordination is decoupled from device connections, so you can scale client capacity independently without enlarging the core quorum.</td></tr>
      <tr><td><strong>Built-In Local Persistence</strong></td><td>Offline messages, persistent sessions, retained messages, Last Will messages, and rules are stored on disk automatically—no external database is needed to survive restarts.</td></tr>
      <tr><td><strong>High Concurrency &amp; Low Latency</strong></td><td>Unified support for MQTT 3.1.1, MQTT 5.0, and WebSocket delivers smooth, consistent latency under heavy concurrent subscriptions and bursts.</td></tr>
      <tr><td><strong>Native SQL Rules &amp; Data Bridging</strong></td><td>Filter, transform, and route device payloads with SQL directly to Kafka, relational databases, webhooks, or other MQTT topics.</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-roles">Node Roles: Core vs. Replicant</h2>
<figure class="doc-diagram">
  <div class="doc-diagram-scroll">
    <svg viewBox="0 0 880 540" role="img" aria-labelledby="jmqx-arch-en-title">
      <title id="jmqx-arch-en-title">JMQX Core and Replicant Cluster Architecture Diagram</title>
      <defs>
        <marker id="arch-en-arrow-sky" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#7dd3fc"/>
        </marker>
        <marker id="arch-en-arrow-cyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#38bdf8"/>
        </marker>
        <marker id="arch-en-arrow-emerald" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#34d399"/>
        </marker>
      </defs>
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
      <g stroke="#7dd3fc" stroke-width="1.8" fill="none" marker-end="url(#arch-en-arrow-sky)">
        <path d="M147.5 66 L245 108"/>
        <path d="M342.5 66 L375 108"/>
        <path d="M537.5 66 L505 108"/>
        <path d="M732.5 66 L635 108"/>
      </g>
      <rect x="130" y="110" width="620" height="48" rx="12" fill="#13223b" stroke="#7dd3fc" stroke-width="1.6"/>
      <text x="440" y="131" text-anchor="middle" fill="#f8fafc" font-size="13.5" font-weight="700">L4 Load Balancer (HAProxy / Nginx / Cloud NLB / K8s Service)</text>
      <text x="440" y="148" text-anchor="middle" fill="#7dd3fc" font-size="11">Entry Ports: MQTT 1883 · MQTTS 8883 · WS 8083 · WSS 8084</text>
      <g stroke="#7dd3fc" stroke-width="1.9" fill="none" marker-end="url(#arch-en-arrow-sky)">
        <path d="M270 158 L170 218"/>
        <path d="M440 158 L440 218"/>
        <path d="M610 158 L710 218"/>
      </g>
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
      <g stroke="#38bdf8" stroke-width="2.2" fill="none" marker-start="url(#arch-en-arrow-cyan)" marker-end="url(#arch-en-arrow-cyan)">
        <line x1="274" y1="254" x2="336" y2="254"/>
        <line x1="544" y1="254" x2="606" y2="254"/>
      </g>
      <text x="305" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="575" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="440" y="306" text-anchor="middle" fill="#7dd3fc" font-size="11" font-weight="600">Port 7900 · Direct message forwarding (bypasses Core)</text>
      <g stroke="#34d399" stroke-width="1.9" stroke-dasharray="5 4" fill="none" marker-start="url(#arch-en-arrow-emerald)" marker-end="url(#arch-en-arrow-emerald)">
        <line x1="170" y1="322" x2="170" y2="360"/>
        <line x1="440" y1="322" x2="440" y2="360"/>
        <line x1="710" y1="322" x2="710" y2="360"/>
      </g>
      <rect x="260" y="328" width="360" height="24" rx="12" fill="#0b1220" stroke="rgba(52,211,153,0.6)"/>
      <text x="440" y="344" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="700">Port 7800 · Sync routes, SQL rules &amp; session ownership</text>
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
      <g stroke="#34d399" stroke-width="2" fill="none" marker-start="url(#arch-en-arrow-emerald)" marker-end="url(#arch-en-arrow-emerald)">
        <line x1="274" y1="436" x2="336" y2="436"/>
        <line x1="544" y1="436" x2="606" y2="436"/>
      </g>
      <text x="305" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="575" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="440" y="488" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="600">Port 17800 · Consensus &amp; auto-failover (tolerates 1 failure with 3 nodes)</text>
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
  <figcaption>JMQX Core + Replicant separated architecture. See <a href="#deployment" style="color:#6ee7b7">Multi-Node Cluster Deployment &amp; TLS →</a> for step-by-step message flow and launch commands.</figcaption>
</figure>
<h3>Core Nodes (Cluster State &amp; Coordination)</h3>
<ul>
  <li>Maintain authoritative cluster state, including configuration, rules, blacklist, membership, global subscriptions, retained messages, and cluster-wide session uniqueness (connecting with an existing Client ID automatically takes over the previous session).</li>
  <li>In production, deploy <strong>3 or 5 Core nodes</strong> to form a fault-tolerant quorum that keeps coordinating even if a node goes offline.</li>
  <li>Stream routing updates to all Replicant nodes so every worker stays synchronized for efficient delivery.</li>
</ul>
<h3>Replicant Nodes (Scalable Client Connection Workers)</h3>
<ul>
  <li>Terminate MQTT, MQTTS, WebSocket, and WSS connections from devices and apps while holding a read-only local copy of global routing state.</li>
  <li>When a message targets a subscriber on another node, Replicants forward it <strong>directly to the peer node</strong>—<strong>without routing payload traffic through Core nodes</strong>.</li>
  <li>Stay lightweight to add or remove, letting you scale out during traffic peaks and scale back down cleanly.</li>
</ul>

<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Topology</th><th>Node Composition</th><th>When to Use</th></tr></thead>
    <tbody>
      <tr><td><strong>Single Node</strong></td><td>1 Core node (also accepts clients)</td><td>Local development, testing, edge gateways, or small deployments</td></tr>
      <tr><td><strong>Small HA Cluster</strong></td><td>3 Core nodes (also accept clients)</td><td>Production workloads needing high availability with moderate connection counts</td></tr>
      <tr><td><strong>Large Elastic Cluster</strong></td><td>3 or 5 Core + N Replicant nodes</td><td>High-scale IoT fleets, heavy message fan-out, and independent horizontal scaling</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-hotpath">End-to-End Message Flow</h2>
<p>From device connection to external system integration, every message flows through five clear stages:</p>
<ol>
  <li><strong>Connect &amp; Authenticate</strong>: A client connects over TCP, TLS, WebSocket, or WSS. JMQX checks the blacklist and connection rate limits, verifies credentials against the configured auth chain (built-in database, Redis, HTTP, etc.), and registers the session across the cluster (taking over any duplicate Client ID).</li>
  <li><strong>Publish &amp; Authorize</strong>: The client publishes a message (resolving MQTT 5.0 Topic Alias if used). JMQX applies per-client and per-IP rate limits and verifies publish ACL permissions before accepting the payload.</li>
  <li><strong>Evaluate SQL Rules</strong>: Matching SQL rules filter, enrich, or transform the payload concurrently alongside message delivery, keeping client throughput responsive.</li>
  <li><strong>Deliver to Subscribers</strong>: JMQX matches exact, wildcard, and shared (<code>$share</code>) subscriptions, delivers directly to local sessions, and forwards cross-node messages straight to peer nodes holding remote subscribers. For offline persistent sessions, messages are queued according to QoS and message expiry and drained within MQTT 5.0 <code>Receive Maximum</code> flow-control limits upon reconnect.</li>
  <li><strong>Forward to External Systems</strong>: Triggered rule actions are batched and sent asynchronously to Kafka, JDBC databases, HTTP webhooks, or republished MQTT topics—isolating slow or unavailable downstream systems from broker messaging latency.</li>
</ol>

<h2 id="arch-modules">Horizontal Scaling, Fault Tolerance &amp; Upgrades</h2>
<h3>Horizontal Scaling</h3>
<p>When connection counts, TLS handshakes, or fan-out volume grow, add more <strong>Replicant</strong> nodes behind your Layer-4 TCP/WebSocket load balancer (or let Kubernetes HPA scale them automatically). Each new node discovers the cluster, syncs routing state, and starts serving clients once <code>/readyz</code> turns green.</p>

<h3>Handling Node Failures</h3>
<ul>
  <li><strong>Replicant failure</strong>: Core nodes and healthy Replicants keep running normally. Once the load balancer removes the failed worker, devices reconnect to healthy nodes and persistent sessions resume smoothly.</li>
  <li><strong>Core failure</strong>: A 3-node Core group tolerates 1 failure and a 5-node group tolerates 2 failures. Surviving nodes automatically elect a new leader to preserve consistency for configuration, rules, and sessions.</li>
  <li><strong>Downstream integration failure</strong>: Asynchronous batching and isolation buffer transient slowdowns or outages in Kafka, databases, or webhooks without disrupting MQTT traffic.</li>
</ul>

<h3>Rolling Upgrades</h3>
<p>Before upgrading or restarting a node, trigger <strong>graceful draining</strong> from the <strong>Node Operations</strong> page in the admin console or via REST API. The node marks <code>/readyz</code> unready so load balancers stop sending new connections, then disconnects existing clients at a controlled rate to avoid reconnect storms and enable smooth, zero-downtime upgrades.</p>
`
  }
];
