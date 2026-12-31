export const START_CHAPTERS = [
  {
    id: "quickstart",
    group: "Getting Started",
    title: "Installation & Quick Start",
    breadcrumb: "Getting Started / Quick Start",
    lead: "This section covers JMQX v2.2 system requirements, four startup options (Docker, Docker Compose, Fat JAR, and dev mode), and a post-startup checklist for health probes and the admin console.",
    source: "README.md",
    html: `
<h2 id="qs-requirements">Version & Dependency Matrix</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Component</th><th>Version</th><th>Role & Notes</th></tr></thead>
    <tbody>
      <tr><td>JDK</td><td><strong>25 LTS</strong></td><td>Enables Generational ZGC, Compact Object Headers, and pinning-free virtual threads (JEP 491)</td></tr>
      <tr><td>Maven</td><td>3.9+</td><td>Multi-module reactor build and execution (10 modules total)</td></tr>
      <tr><td>Netty</td><td><code>4.2.5.Final</code></td><td>Native <code>io_uring</code> / Epoll / KQueue / NIO transports and zero-copy <code>ByteBuf</code></td></tr>
      <tr><td>SOFAJRaft</td><td><code>1.4.0</code></td><td><code>ConsensusEngine</code> SPI + Multi-Raft sharded consensus (sharing a single RPC server)</td></tr>
      <tr><td>RocksDB JNI</td><td><code>9.2.1</code></td><td>Unified single-instance, 9-column-family persistence engine (conflicting <code>rocketmq-rocksdb</code> excluded)</td></tr>
      <tr><td>Caffeine</td><td><code>3.2.0</code></td><td>Bounded W-TinyLFU local cache for Auth / ACL</td></tr>
      <tr><td>Lettuce</td><td><code>6.5.5.RELEASE</code></td><td>Single multiplexed persistent Redis connection (ACL lookups coalesced into a single <code>MGET</code>)</td></tr>
      <tr><td>Jackson / SnakeYAML</td><td><code>2.18.2</code> / <code>2.2</code></td><td>Lazy JSON parsing for the SQL rule engine and declarative YAML loading</td></tr>
      <tr><td>Micrometer</td><td><code>1.14.5</code></td><td>Prometheus <code>/metrics</code> export and JVM/ZGC bindings</td></tr>
    </tbody>
  </table>
</div>

<h2 id="qs-docker">Option 1: One-Command Docker Launch</h2>
<p>The root <code>Dockerfile</code> uses a multi-stage build (compiling with <code>maven:3.9.11-eclipse-temurin-25</code> and running on <code>eclipse-temurin:25-jre</code>), with Generational ZGC and Compact Object Headers enabled by default:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git
cd jmqx
docker build -t jmqx:2.2.0 .

docker run --rm --name jmqx \\
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -e JMQX_JAVA_OPTS="-Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.broker.host=0.0.0.0" \\
  -v $(pwd)/data:/opt/jmqx/data \\
  jmqx:2.2.0</code></pre>
</div>

<h2 id="qs-compose">Option 2: Standalone Persistent Docker Compose Deployment</h2>
<p>To mount an external <code>rules.yaml</code> and customize JVM options, use the following <code>docker-compose.yml</code>:</p>
<div class="code-block">
  <div class="code-head"><span>docker-compose.yml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>services:
  jmqx:
    image: jmqx:2.2.0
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
        -Djmqx.storage.durability=balanced
        -Djmqx.rules.file=/opt/jmqx/rules.yaml
    volumes:
      - ./data:/opt/jmqx/data
      - ./rules.yaml:/opt/jmqx/rules.yaml:ro
    healthcheck:
      test: ["CMD", "curl", "-sf", "http://127.0.0.1:18081/readyz"]
      interval: 10s
      timeout: 3s
      retries: 3</code></pre>
</div>

<h2 id="qs-jar">Option 3: Build & Run the Fat JAR with JDK 25</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. Compile and run unit tests across all 10 modules
mvn -B clean test

# 2. Package the executable Fat JAR (~153 MB, written to jmqx-app/target/jmqx-app.jar)
mvn -B -pl jmqx-app -am -DskipTests package

# 3. Start with production JVM flags
java \\
  -Xms2g -Xmx2g \\
  -XX:+UseZGC \\
  -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.storage.rocksdb.path=data/jmqx-rocksdb \\
  -Djmqx.storage.durability=balanced \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>

<h2 id="qs-dev">Option 4: Quick Start in Development Mode</h2>
<p>The project already configures the required JDK <code>--add-opens</code> flags in <code>.mvn/jvm.config</code>. For local development and debugging, run:</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>mvn -pl jmqx-app -am exec:java</code></pre>
</div>

<h2 id="qs-verify">Startup Checklist & Health Probes</h2>
<p>Once startup completes (default cold start is &lt; 1 second), verify the following log lines and HTTP endpoints:</p>
<ol>
  <li><code>[ROCKSDB][UNIFIED] opened path=... columnFamilies=9</code> — the unified 9-column-family engine is ready.</li>
  <li><code>AdminPanelServer started ... :18081</code> — the admin console, API v2, and monitoring endpoints are ready.</li>
  <li>Check runtime health via the unauthenticated probes and Prometheus metrics endpoint:</li>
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
  <p>Open <code>http://127.0.0.1:18081/admin/</code> in your browser (default admin credentials: <code>admin</code> / <code>public</code>) to inspect the cluster overview, connected clients, blacklist, Auth/ACL, bridges, <strong>SQL Rule Engine</strong>, and <strong>Node Operations</strong> pages. Change the default password immediately in production.</p>
</div>
`
  },
  {
    id: "connect-clients",
    group: "Getting Started",
    title: "Connecting Clients & SDK Examples",
    breadcrumb: "Getting Started / Connect Clients",
    lead: "Verify TCP and WebSocket connectivity and explore MQTT 5.0 features using Mosquitto CLI, Java Eclipse Paho MQTTv5, Python paho-mqtt v2, and browser/Node.js MQTT.js.",
    source: "jmqx-transport/src/main/java/com/jmqx/transport/NettyMqttEndpointServer.java",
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
<p>Demonstrates persistent sessions, Topic Alias, User Properties, and MQTT 5.0 options:</p>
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
    lead: "JMQX v2 adopts a cloud-native architecture that separates the control plane (Core Multi-Raft) from the access plane (Replicant). The entire pipeline is rebuilt for Java 25 LTS and Netty 4.2 native transports to eliminate lock contention and unnecessary memory copies.",
    source: "docs/10-v2-architecture-design.md",
    html: `
<h2 id="arch-adr">Key Architecture Decision Records (ADR-01 to ADR-04)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>ADR</th><th>Decision</th><th>Key Benefit</th></tr></thead>
    <tbody>
      <tr><td><code>ADR-01</code></td><td>Adopt <strong>Java 25 LTS</strong> directly</td><td>Generational ZGC (sub-millisecond pauses), Compact Object Headers, and pinning-free virtual threads</td></tr>
      <tr><td><code>ADR-02</code></td><td>Allow breaking evolution of v2 config and Admin API</td><td>Unified configuration model, modular REST API v2, and a Vue 3 admin console</td></tr>
      <tr><td><code>ADR-03</code></td><td>Full EMQX-style SQL rule engine</td><td>Dedicated <code>jmqx-rule</code> module with reflection-free compiled AST and isolated micro-batched sinks</td></tr>
      <tr><td><code>ADR-04</code></td><td>Abstract the <code>ConsensusEngine</code> SPI</td><td>Evolves SOFAJRaft into Multi-Raft sharded consensus while keeping the consensus backend swappable</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-roles">Node Roles: Core vs. Replicant</h2>
<h3>Core Nodes (Stateful Majority Quorum)</h3>
<ul>
  <li>Form 3- or 5-node <strong>Multi-Raft</strong> consensus groups, sharding <code>control</code> (config, rules, blacklist, membership), <code>route-0..K-1</code> (subscriptions and retained messages), and <code>session-0..K-1</code> (global session uniqueness and kickouts).</li>
  <li>Run <code>NettyMetadataCoreServer</code> (default port <code>7800</code>), handling full-duplex multiplexed RPC on virtual threads and batching writes via <code>submitBatch</code> (coalescing up to 64 keys).</li>
  <li>Push incremental metadata streams and routing snapshots to Replicants while maintaining a <code>200,000</code>-event replay buffer (<code>replay.maxEvents</code>).</li>
</ul>
<h3>Replicant Nodes (Stateless Horizontal Scaling)</h3>
<ul>
  <li>Terminate massive numbers of persistent MQTT / MQTTS / WS / WSS client connections while keeping a local read-only replica of global routes.</li>
  <li>Forward metadata mutations to the owning domain Leader via <code>NettyMetadataCommandGateway</code> (up to 4,096 in-flight requests per endpoint).</li>
  <li>Forward application messages directly to target peers over striped Direct <code>ByteBuf</code> TLV persistent connections in <code>NettyClusterMessageTransport</code> (default 2 connections per peer, ordered by topic hash), <strong>bypassing Core nodes entirely</strong>.</li>
</ul>

<h2 id="arch-hotpath">PUBLISH Message Hot Path</h2>
<ol>
  <li><strong>Ingress decoding</strong>: All four listeners share a Netty 4.2 native <code>MultiThreadIoEventLoopGroup</code> (auto-probing <code>io_uring → epoll → kqueue → nio</code>). <code>preparePublish</code> calls <code>retainSlice</code> directly to preserve the Direct <code>ByteBuf</code>.</li>
  <li><strong>Topic Alias & rate limiting</strong>: Resolves the per-connection <code>TopicAliasTable</code> and applies rate limiting by <code>clientId</code> / IP (<code>fixed_window / sliding_window / token_bucket</code>).</li>
  <li><strong>Publish ACL authorization</strong>: Takes <code>tryAuthorizeFast</code> first (completes directly on the EventLoop on Caffeine cache hit with zero thread hops). On cache miss, dispatches to <code>VirtualThreadBulkheadExecutor</code> (max concurrency 512) and preserves per-channel order via <code>ChannelTaskSequencer</code>.</li>
  <li><strong>SQL rule engine evaluation</strong>: <code>RuleEngine.onPublish</code> reads an immutable index snapshot (exact map + wildcard list), evaluates lock-free, and enqueues matching <code>RuleActionEvent</code> items into each sink's queue without blocking.</li>
  <li><strong>Local two-tier routing & zero-copy fan-out</strong>: Tier 1 exact map O(1) + Tier 2 lazily initialized regex-free Trie. QoS 0 broadcasts reuse pre-encoded wire frames (encoded once for v3.1.1 and once for v5.0), and outbound delivery enforces <code>Receive Maximum</code> backpressure or spools into <code>MQueue</code>.</li>
  <li><strong>Cross-node forwarding</strong>: When <code>DefaultGlobalSubscriptionRegistry</code> returns remote nodes, <code>AsyncClusterMessageDispatcher</code> sends directly to the target peer over striped TLV connections.</li>
</ol>

<h2 id="arch-modules">10-Module Code Structure & Responsibilities</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Module</th><th>Core Classes / Capabilities</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx-common</code></td><td><code>TopicMatcher</code> (zero-allocation), <code>SharedSubscription</code>, logging bootstrap</td></tr>
      <tr><td><code>jmqx-protocol</code></td><td><code>ClientAuthenticator</code>, <code>AuthResult</code>, <code>ClientBlacklist</code></td></tr>
      <tr><td><code>jmqx-rule</code></td><td><code>RuleEngine</code>, <code>RuleSqlParser</code>, <code>CompiledRuleSql</code>, <code>AbstractBatchedRuleSink</code></td></tr>
      <tr><td><code>jmqx-plugin</code></td><td>Caffeine caching, Lettuce Redis, resident built-in DB, <code>KafkaBatchedRuleSink</code>, <code>JdbcBatchedRuleSink</code></td></tr>
      <tr><td><code>jmqx-cluster</code></td><td><code>ConsensusEngine</code>, <code>SofaJraftConsensusEngine</code>, <code>MetadataWireCodec</code>, <code>ClusterMembershipHeartbeatService</code></td></tr>
      <tr><td><code>jmqx-core</code></td><td><code>MqttBrokerMessageHandler</code>, <code>PublishRouter</code>, <code>UnifiedRocksDbEngine</code>, <code>BrokerTimerWheel</code>, <code>SessionStateManager</code></td></tr>
      <tr><td><code>jmqx-transport</code></td><td><code>NettyTransportSupport</code>, <code>NettyMqttEndpointServer</code>, <code>NettyMqttChannelHandler</code></td></tr>
      <tr><td><code>jmqx-bench</code></td><td><code>JmqxBenchApplication</code> (Netty 4.2 + <code>PooledByteBufAllocator</code>)</td></tr>
      <tr><td><code>jmqx-app</code></td><td><code>JmqxApplication</code>, <code>AdminApiV2Router</code>, <code>BrokerMetricsRegistry</code>, <code>GracefulDrainController</code>, <code>RocksDbRuleStore</code></td></tr>
    </tbody>
  </table>
</div>
`
  }
];
