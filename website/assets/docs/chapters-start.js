export const START_CHAPTERS = [
  {
    id: "quickstart",
    group: "入门与快速开始",
    title: "安装与快速启动",
    breadcrumb: "入门与快速开始 / Quick Start",
    lead: "本节介绍 JMQX v2.2 的环境要求、Docker / Docker Compose / Fat JAR / 开发态四种启动方式，以及首次启动后的健康探针与控制台验证清单。",
    source: "README.md",
    html: `
<h2 id="qs-requirements">版本与依赖矩阵</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>组件</th><th>版本</th><th>作用与说明</th></tr></thead>
    <tbody>
      <tr><td>JDK</td><td><strong>25 LTS</strong></td><td>启用 Generational ZGC、Compact Object Headers、无 Pinning 虚拟线程（JEP 491）</td></tr>
      <tr><td>Maven</td><td>3.9+</td><td>多模块 reactor 构建与运行（共 10 个模块）</td></tr>
      <tr><td>Netty</td><td><code>4.2.5.Final</code></td><td>原生 <code>io_uring</code> / Epoll / KQueue / NIO 传输与零拷贝 <code>ByteBuf</code></td></tr>
      <tr><td>SOFAJRaft</td><td><code>1.4.0</code></td><td><code>ConsensusEngine</code> SPI + Multi-Raft 分片共识（共享单一 RPC Server）</td></tr>
      <tr><td>RocksDB JNI</td><td><code>9.2.1</code></td><td>统一单实例 9 列族持久化引擎（已排除冲突的 <code>rocketmq-rocksdb</code>）</td></tr>
      <tr><td>Caffeine</td><td><code>3.2.0</code></td><td>Auth / ACL 有界 W-TinyLFU 本地缓存</td></tr>
      <tr><td>Lettuce</td><td><code>6.5.5.RELEASE</code></td><td>单条多路复用长连接 Redis 客户端（ACL 合并为单次 <code>MGET</code>）</td></tr>
      <tr><td>Jackson / SnakeYAML</td><td><code>2.18.2</code> / <code>2.2</code></td><td>SQL 规则引擎 JSON 惰性解析与声明式 YAML 加载</td></tr>
      <tr><td>Micrometer</td><td><code>1.14.5</code></td><td>Prometheus <code>/metrics</code> 指标导出与 JVM/ZGC 绑定</td></tr>
    </tbody>
  </table>
</div>

<h2 id="qs-docker">方式一：Docker 一键体验</h2>
<p>根目录 <code>Dockerfile</code> 采用多阶段构建（<code>maven:3.9.11-eclipse-temurin-25</code> 编译，<code>eclipse-temurin:25-jre</code> 运行），默认开启 Generational ZGC 与 Compact Object Headers：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git
cd jmqx
docker build -t jmqx:2.2.0 .

docker run --rm --name jmqx \\
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -e JMQX_JAVA_OPTS="-Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.broker.host=0.0.0.0" \\
  -v $(pwd)/data:/opt/jmqx/data \\
  jmqx:2.2.0</code></pre>
</div>

<h2 id="qs-compose">方式二：Docker Compose 单机持久化部署</h2>
<p>如需挂载外部 <code>rules.yaml</code> 与自定义 JVM 参数，可使用如下 <code>docker-compose.yml</code>：</p>
<div class="code-block">
  <div class="code-head"><span>docker-compose.yml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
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

<h2 id="qs-jar">方式三：JDK 25 编译并运行 Fat JAR</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 全量 10 模块编译与单元测试
mvn -B clean test

# 2. 打包可执行 Fat JAR（产物约 153 MB，位于 jmqx-app/target/jmqx-app.jar）
mvn -B -pl jmqx-app -am -DskipTests package

# 3. 生产参数启动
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

<h2 id="qs-dev">方式四：开发态快速启动</h2>
<p>项目已在 <code>.mvn/jvm.config</code> 中配置好 JDK 模块开放参数，开发调试时直接执行：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>mvn -pl jmqx-app -am exec:java</code></pre>
</div>

<h2 id="qs-verify">启动核对清单与健康探针</h2>
<p>启动完成后（默认冷启动 &lt; 1 秒），依次确认以下关键日志与端点：</p>
<ol>
  <li><code>[ROCKSDB][UNIFIED] opened path=... columnFamilies=9</code> — 统一 9 列族引擎已就绪。</li>
  <li><code>AdminPanelServer started ... :18081</code> — 管理控制台、API v2 与监控端点已就绪。</li>
  <li>通过无鉴权探针与 Prometheus 端点验证运行态：</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>curl -i http://127.0.0.1:18081/healthz
# HTTP/1.1 200 OK -> {"status":"UP"}

curl -i http://127.0.0.1:18081/readyz
# HTTP/1.1 200 OK -> {"status":"READY"}

curl -s http://127.0.0.1:18081/metrics | grep -E '^(jmqx_|jvm_gc_pause_seconds_max)' | head -n 20</code></pre>
</div>
<div class="callout tip">
  <strong class="callout-title">管理控制台入口</strong>
  <p>浏览器打开 <code>http://127.0.0.1:18081/admin/</code>（默认管理员 <code>admin</code> / <code>public</code>），即可查看集群概览、在线客户端、黑名单、Auth/ACL、桥接、<strong>SQL 规则引擎</strong> 与 <strong>节点运维</strong> 页面。生产环境请立即修改默认密码。</p>
</div>
`
  },
  {
    id: "connect-clients",
    group: "入门与快速开始",
    title: "客户端接入与 SDK 示例",
    breadcrumb: "入门与快速开始 / Connect Clients",
    lead: "通过 Mosquitto CLI、Java Eclipse Paho MQTTv5、Python paho-mqtt v2 以及浏览器/Node.js MQTT.js 快速验证 TCP 与 WebSocket 接入，并体验 MQTT 5.0 特性。",
    source: "jmqx-transport/src/main/java/com/jmqx/transport/NettyMqttEndpointServer.java",
    html: `
<h2 id="sdk-ports">默认接入地址一览</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>接入协议</th><th>默认地址</th><th>默认状态</th><th>备注</th></tr></thead>
    <tbody>
      <tr><td>MQTT over TCP</td><td><code>tcp://127.0.0.1:1883</code></td><td>启用</td><td>支持 MQTT 3.1.1 与 5.0</td></tr>
      <tr><td>MQTTS (TLS)</td><td><code>ssl://127.0.0.1:8883</code></td><td>关闭</td><td>需配置 PEM 证书与私钥后开启</td></tr>
      <tr><td>WebSocket</td><td><code>ws://127.0.0.1:8083/mqtt</code></td><td>启用</td><td>默认握手路径 <code>/mqtt</code></td></tr>
      <tr><td>WSS (TLS)</td><td><code>wss://127.0.0.1:8084/mqtt</code></td><td>关闭</td><td>与 MQTTS 共用同一组 TLS 证书配置</td></tr>
    </tbody>
  </table>
</div>

<h2 id="sdk-cli">Mosquitto CLI（MQTT 5.0）</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 终端 1：以 MQTT 5.0 持久会话订阅（session-expiry=3600s）
mosquitto_sub -h 127.0.0.1 -p 1883 -i sub-01 -V mqttv5 -c \\
  -D connect session-expiry-interval 3600 \\
  -t 'sensors/+/data' -q 1 -v

# 终端 2：带消息过期时间与 User Properties 发布 JSON
mosquitto_pub -h 127.0.0.1 -p 1883 -i pub-01 -V mqttv5 \\
  -t 'sensors/room1/data' -q 1 \\
  -D publish message-expiry-interval 60 \\
  -D publish user-property region cn-east \\
  -m '{"temp":84.2,"unit":"c"}'

# 共享订阅验证（启动两个消费者观察负载均衡）
mosquitto_sub -h 127.0.0.1 -p 1883 -t '$share/workers/sensors/+/data' -v</code></pre>
</div>

<h2 id="sdk-java">Java（Eclipse Paho MQTTv5）</h2>
<p>演示如何启用持久会话、Topic Alias、User Properties 与 MQTT 5.0 回调：</p>
<div class="code-block">
  <div class="code-head"><span>Mqtt5QuickStart.java</span><button type="button" class="copy-btn" data-copy>复制</button></div>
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

<h2 id="sdk-python">Python（paho-mqtt v2）</h2>
<div class="code-block">
  <div class="code-head"><span>mqtt5_demo.py</span><button type="button" class="copy-btn" data-copy>复制</button></div>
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

<h2 id="sdk-js">JavaScript（MQTT.js over WebSocket）</h2>
<p>浏览器端与管理控制台内置实时监控均通过 <code>ws://&lt;host&gt;:8083/mqtt</code> 接入：</p>
<div class="code-block">
  <div class="code-head"><span>ws-demo.js</span><button type="button" class="copy-btn" data-copy>复制</button></div>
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
    group: "入门与快速开始",
    title: "核心概念与系统架构",
    breadcrumb: "入门与快速开始 / Architecture",
    lead: "JMQX v2 采用控制面（Core Multi-Raft）与接入面（Replicant）分离的云原生架构，全链路针对 Java 25 LTS 与 Netty 4.2 原生传输重构，消除锁竞争与内存拷贝瓶颈。",
    source: "docs/10-v2-architecture-design.md",
    html: `
<h2 id="arch-adr">关键架构决策（ADR-01 ~ ADR-04）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>决策编号</th><th>决策内容</th><th>核心收益</th></tr></thead>
    <tbody>
      <tr><td><code>ADR-01</code></td><td>直上 <strong>Java 25 LTS</strong></td><td>分代 ZGC（亚毫秒停顿）、Compact Object Headers、无 Pinning 虚拟线程</td></tr>
      <tr><td><code>ADR-02</code></td><td>允许 v2 配置与 Admin API 破坏性演进</td><td>统一配置模型、模块化的 REST API v2 与 Vue 3 控制台</td></tr>
      <tr><td><code>ADR-03</code></td><td>完整 EMQX 风格 SQL 规则引擎</td><td>独立 <code>jmqx-rule</code> 模块，无反射编译期 AST + 隔离微批 Sink</td></tr>
      <tr><td><code>ADR-04</code></td><td>抽象 <code>ConsensusEngine</code> SPI</td><td>SOFAJRaft 演进为 Multi-Raft 分片共识，支持未来替换共识实现</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-roles">节点角色：Core 与 Replicant</h2>
<h3>Core 节点（有状态多数派）</h3>
<ul>
  <li>组成 3 或 5 节点 <strong>Multi-Raft</strong> 共识组，分片承载 <code>control</code>（配置/规则/黑名单/成员）、<code>route-0..K-1</code>（订阅/Retained）与 <code>session-0..K-1</code>（全局会话唯一性与踢出）。</li>
  <li>运行 <code>NettyMetadataCoreServer</code>（默认端口 <code>7800</code>），以虚拟线程处理全双工多路复用 RPC，并通过微批 <code>submitBatch</code>（最多聚合 64 key）提高写入吞吐。</li>
  <li>向 Replicant 推送增量元数据流与路由快照，维护 <code>200,000</code> 条重放缓冲（<code>replay.maxEvents</code>）。</li>
</ul>
<h3>Replicant 节点（无状态水平扩容）</h3>
<ul>
  <li>承载海量 MQTT / MQTTS / WS / WSS 客户端长连接，持有本地只读全局路由副本。</li>
  <li>通过 <code>NettyMetadataCommandGateway</code>（每端点最多 4,096 在途请求）将元数据变更转发至对应域 Leader。</li>
  <li>通过 <code>NettyClusterMessageTransport</code> 的条带化 Direct <code>ByteBuf</code> TLV 长连接（默认每 Peer 2 条，按 topic 哈希保序）直接与目标节点转发业务消息，<strong>不绕行 Core</strong>。</li>
</ul>

<h2 id="arch-hotpath">PUBLISH 消息热路径剖析</h2>
<ol>
  <li><strong>接入解码</strong>：四端口共享 Netty 4.2 原生 <code>MultiThreadIoEventLoopGroup</code>（自动探测 <code>io_uring → epoll → kqueue → nio</code>），<code>preparePublish</code> 直接 <code>retainSlice</code> 保留 Direct <code>ByteBuf</code>。</li>
  <li><strong>Topic Alias 与限流</strong>：解析连接级 <code>TopicAliasTable</code>，按 <code>clientId</code> / IP 执行限流检查（<code>fixed_window / sliding_window / token_bucket</code>）。</li>
  <li><strong>发布 ACL 鉴权</strong>：优先走 <code>tryAuthorizeFast</code>（命中 Caffeine 缓存直接在 EventLoop 完成，零线程切换）；未命中时提交至 <code>VirtualThreadBulkheadExecutor</code>（最大并发 512）并按通道 <code>ChannelTaskSequencer</code> 保序完成。</li>
  <li><strong>SQL 规则引擎匹配</strong>：<code>RuleEngine.onPublish</code> 读取不可变索引快照（精确表 + 通配符列表），无锁求值并将命中的 <code>RuleActionEvent</code> 非阻塞投递到各 Sink 队列。</li>
  <li><strong>本地双层路由与零拷贝扇出</strong>：Tier 1 精确表 O(1) + Tier 2 懒初始化无正则 Trie；QoS 0 广播复用预编码线帧（v3.1.1 / v5.0 各编码一次），出站按 <code>Receive Maximum</code> 执行背压或写入 <code>MQueue</code>。</li>
  <li><strong>跨节点转发</strong>：若 <code>DefaultGlobalSubscriptionRegistry</code> 返回远端节点，通过 <code>AsyncClusterMessageDispatcher</code> 与条带化 TLV 连接直发目标节点。</li>
</ol>

<h2 id="arch-modules">10 模块代码结构与职责</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>模块</th><th>核心类 / 能力</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx-common</code></td><td><code>TopicMatcher</code>（零分配）、<code>SharedSubscription</code>、日志引导</td></tr>
      <tr><td><code>jmqx-protocol</code></td><td><code>ClientAuthenticator</code>、<code>AuthResult</code>、<code>ClientBlacklist</code></td></tr>
      <tr><td><code>jmqx-rule</code></td><td><code>RuleEngine</code>、<code>RuleSqlParser</code>、<code>CompiledRuleSql</code>、<code>AbstractBatchedRuleSink</code></td></tr>
      <tr><td><code>jmqx-plugin</code></td><td>Caffeine 缓存、Lettuce Redis、常驻内置 DB、<code>KafkaBatchedRuleSink</code>、<code>JdbcBatchedRuleSink</code></td></tr>
      <tr><td><code>jmqx-cluster</code></td><td><code>ConsensusEngine</code>、<code>SofaJraftConsensusEngine</code>、<code>MetadataWireCodec</code>、<code>ClusterMembershipHeartbeatService</code></td></tr>
      <tr><td><code>jmqx-core</code></td><td><code>MqttBrokerMessageHandler</code>、<code>PublishRouter</code>、<code>UnifiedRocksDbEngine</code>、<code>BrokerTimerWheel</code>、<code>SessionStateManager</code></td></tr>
      <tr><td><code>jmqx-transport</code></td><td><code>NettyTransportSupport</code>、<code>NettyMqttEndpointServer</code>、<code>NettyMqttChannelHandler</code></td></tr>
      <tr><td><code>jmqx-bench</code></td><td><code>JmqxBenchApplication</code>（Netty 4.2 + <code>PooledByteBufAllocator</code>）</td></tr>
      <tr><td><code>jmqx-app</code></td><td><code>JmqxApplication</code>、<code>AdminApiV2Router</code>、<code>BrokerMetricsRegistry</code>、<code>GracefulDrainController</code>、<code>RocksDbRuleStore</code></td></tr>
    </tbody>
  </table>
</div>
`
  }
];
