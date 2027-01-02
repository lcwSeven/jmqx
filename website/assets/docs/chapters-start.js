export const START_CHAPTERS = [
  {
    id: "download",
    group: "入门与快速开始",
    title: "下载与获取",
    breadcrumb: "入门与快速开始 / Download",
    lead: "提供 JMQX 预编译发行包（GitHub Releases）、Docker 镜像构建、源码打包以及 Kubernetes 部署清单等多种获取方式，按你的运行环境选择即可。",
    html: `
<h2 id="dl-download">下载最新版本</h2>
<div class="dl-panel">
  <div class="dl-file">
    <span class="dl-version">v1.1.0</span>
    <code>jmqx-v1.1.0.tar.gz</code>
    <span class="dl-meta">约 87 MB · 2027-01-02 发布 · 直接运行需 JDK 25+，也可用下方 Docker 方式</span>
  </div>
  <div class="dl-actions">
    <a class="btn btn-emerald" href="https://github.com/lcwSeven/jmqx/releases/download/v1.1.0/jmqx-v1.1.0.tar.gz"><svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 3v12m0 0 5-5m-5 5-5-5M4 21h16"/></svg>直接下载 jmqx-v1.1.0.tar.gz</a>
    <a class="btn btn-secondary" href="https://github.com/lcwSeven/jmqx/releases/tag/v1.1.0" target="_blank" rel="noreferrer noopener">v1.1.0 Release 页面 ↗</a>
    <a class="btn btn-secondary" href="https://github.com/lcwSeven/jmqx/releases" target="_blank" rel="noreferrer noopener">全部版本（GitHub Releases）↗</a>
  </div>
  <p class="dl-sha">SHA-256：<code>cf799208d24f556c648262e9fa29e4471f38b7f2e5b8b13942f35e36bfb6b207</code>（<a href="https://github.com/lcwSeven/jmqx/releases/download/v1.1.0/SHA256SUMS.txt" target="_blank" rel="noreferrer noopener">SHA256SUMS.txt ↗</a>）</p>
</div>
<p>发行包由仓库的自动发版流水线构建并发布到 GitHub：每当推送 <code>v*</code> 标签（如 <code>v1.1.0</code>），GitHub Actions 会自动运行测试、打包并发布对应的压缩包与校验文件。如 Releases 页面尚未生成最新版本的包，可按下方“Docker 与 Docker Compose”或“从源码构建”的方式获取。</p>

<h2 id="dl-matrix">版本与平台支持</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>项目</th><th>支持范围</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td>当前版本</td><td><code>1.1.0</code></td><td>协议一致性、可靠性与控制台安全加固版本（Java 25 LTS / Netty 4.2.22）；上一版本 <code>1.0.0</code></td></tr>
      <tr><td>发行包</td><td><code>jmqx-v1.1.0.tar.gz</code>（约 87 MB）</td><td>含可执行 <code>jmqx-app.jar</code>、默认配置模板、部署清单与 README；附 <code>SHA256SUMS.txt</code></td></tr>
      <tr><td>操作系统</td><td>Linux (<code>x86_64</code> / <code>arm64</code>)、macOS (<code>arm64</code> / <code>x86_64</code>)、Windows (<code>x86_64</code>)</td><td>Linux 自动启用原生网络加速（<code>io_uring</code> / Epoll），macOS 启用 KQueue。发行包只含 glibc Linux 的原生库，<strong>不支持 Alpine（musl）</strong></td></tr>
      <tr><td>运行时要求</td><td>OpenJDK / Temurin <strong>25 LTS</strong> 或 Docker 24+</td><td>直接运行 JAR 时需预装 Java 25；使用 Docker 则无需本地 JDK</td></tr>
      <tr><td>Kubernetes</td><td>1.24+（含 HPA / StatefulSet）</td><td>仓库 <code>deploy/k8s/</code> 提供开箱即用清单</td></tr>
    </tbody>
  </table>
</div>

<h2 id="dl-whats-new">1.1.0 更新内容</h2>
<div class="callout note">
  <strong class="callout-title">v1.1.0 · 2027-01-02</strong>
  <p>本版本聚焦<strong>协议一致性、可靠性与管理面安全</strong>。完整条目见 <a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md" target="_blank" rel="noreferrer noopener">更新日志（中文）↗</a> / <a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md" target="_blank" rel="noreferrer noopener">Changelog (English) ↗</a>，发布说明见 <a href="https://github.com/lcwSeven/jmqx/releases/tag/v1.1.0" target="_blank" rel="noreferrer noopener">v1.1.0 Release 页面 ↗</a>。要点：</p>
  <ul>
    <li><strong>稳定性</strong>：修复带流量关机时的 JVM 崩溃（先停网络端点再释放存储）；会话接管改为串行，旧连接不再误删新会话、遗嘱不再重复发布；异步落盘按客户端保序，QoS 1/2 inflight 与离线消息不再丢失或“复活”。</li>
    <li><strong>MQTT 5 一致性</strong>：接管时向旧客户端发送 DISCONNECT <code>0x8E</code>；会话恢复遵守 Receive Maximum；UNSUBACK 带 reason code；Retained 回放保留 RETAIN 标志；主题过滤器按规范校验；入站 QoS 2 / 离线消息携带 MQTT 5 属性与消息过期。</li>
    <li><strong>集群</strong>：跨节点转发对慢对端背压；修复同一主题被分流到两条连接的乱序问题；拒绝会截断 Raft 日志的空快照，修复重启后元数据丢失。</li>
    <li><strong>管理控制台</strong>：登录改为会话 token（浏览器不再保存口令）、登录失败锁定、CSRF 防护、静态资源路径加固、端口可选 TLS；默认只监听回环，首次启动生成随机口令。</li>
    <li><strong>认证</strong>：JDBC / Redis 中的密码支持 pbkdf2 / 加盐 sha256 / bcrypt 哈希格式，比较全部常量时间；认证缓存键改为完整凭据。</li>
    <li><strong>打包</strong>：fat jar 由 146 MB 缩至 87 MB；Docker 镜像以非特权用户运行并自带健康检查。</li>
  </ul>
  <p><strong>从 1.0.0 升级</strong>：控制台默认地址、口令生成、<code>publish.noLocalEnabled</code> 默认值、3.1.1 持久会话过期、<code>$SYS</code> 通配匹配、Docker 数据目录属主等行为有变化，升级前请阅读<a href="https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md" target="_blank" rel="noreferrer noopener">更新日志</a>开头的“升级提示”。</p>
</div>

<h2 id="dl-releases">预编译发行包（GitHub Releases）</h2>
<p>通过页面顶部的下载按钮，或 <a href="https://github.com/lcwSeven/jmqx/releases" target="_blank" rel="noreferrer noopener">GitHub Releases 页面 ↗</a> 获取对应版本的压缩包（<code>jmqx-v1.1.0.tar.gz</code>）与校验文件（<code>SHA256SUMS.txt</code>），然后校验并启动：</p>
<div class="code-block">
  <div class="code-head"><span>下载校验并启动（Linux / macOS）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 下载发行包与校验文件（替换版本号为最新 Release）
TAG=v1.1.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/\${TAG}/jmqx-\${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/\${TAG}/SHA256SUMS.txt"

# 2. 校验完整性并解压
sha256sum -c SHA256SUMS.txt   # macOS 可用: shasum -a 256 -c SHA256SUMS.txt
tar -xzf "jmqx-\${TAG}.tar.gz" &amp;&amp; cd "jmqx-\${TAG}"

# 3. 启动 JMQX（含网页控制台 :18081/admin/）
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -jar jmqx-app.jar</code></pre>
</div>
<p>压缩包内包含：<code>jmqx-app.jar</code>（可执行主程序）、<code>config/</code>（全套默认 YAML 配置模板）、<code>deploy/</code>（Kubernetes 与监控大盘清单）、<code>README.md</code> 与 <code>LICENSE</code>。首次启动会在日志中以 WARN 级别打印随机生成的管理员密码（仅一次）。</p>

<h2 id="dl-docker">Docker 与 Docker Compose</h2>
<p>无需安装 JDK 或 Maven，直接使用仓库 <code>Dockerfile</code> 构建并启动镜像：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git &amp;&amp; cd jmqx
docker build -t jmqx:1.1.0 .
docker run --rm -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -v jmqx-data:/opt/jmqx/data jmqx:1.1.0</code></pre>
</div>
<div class="callout note">
  <strong class="callout-title">镜像以非特权用户运行</strong>
  <p>镜像内的进程属于用户 <code>jmqx</code>（uid 1000），并自带基于 <code>/healthz</code> 的 <code>HEALTHCHECK</code>。像上面这样使用<strong>命名卷</strong>会自动获得正确的属主；若绑定宿主机目录（<code>-v $(pwd)/data:/opt/jmqx/data</code>），请先执行 <code>mkdir -p data &amp;&amp; sudo chown -R 1000:1000 data</code>。</p>
</div>

<h2 id="dl-source">从源码构建（JDK 25 + Maven）</h2>
<p>需要定制功能或体验最新 <code>master</code> 分支时，可直接本地编译打包：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git &amp;&amp; cd jmqx
mvn -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar</code></pre>
</div>

<h2 id="dl-k8s">Kubernetes 与监控清单包</h2>
<p>部署到 Kubernetes 时，直接使用仓库中的 <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s" target="_blank" rel="noreferrer noopener">deploy/k8s/ ↗</a> 与 <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/monitoring" target="_blank" rel="noreferrer noopener">deploy/monitoring/ ↗</a>：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml</code></pre>
</div>
<p>获取完成后，继续阅读 <a href="#quickstart">安装与快速启动 →</a> 完成健康检查与首个客户端接入。</p>
`
  },
  {
    id: "quickstart",
    group: "入门与快速开始",
    title: "安装与快速启动",
    breadcrumb: "入门与快速开始 / Quick Start",
    lead: "本节介绍 JMQX 的环境要求、默认端口、四种启动方式（Docker、Docker Compose、Fat JAR 与开发态），以及首次启动后的健康探针与控制台验证步骤。",
    html: `
<h2 id="qs-requirements">系统要求与默认端口</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>项目</th><th>要求 / 推荐值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td>Java 运行时</td><td><strong>Java 25+ LTS</strong></td><td>通过 Docker 运行时无需在宿主机单独安装</td></tr>
      <tr><td>容器环境</td><td>Docker 24+ / Compose v2</td><td>快速体验与容器化部署推荐</td></tr>
      <tr><td>构建工具</td><td>Maven 3.9+</td><td>仅在从源码编译打包时需要</td></tr>
      <tr><td>操作系统</td><td>Linux / macOS / Windows</td><td>生产环境推荐 Linux（x86_64 或 arm64）</td></tr>
      <tr><td>内存与磁盘</td><td>2 GB+ 内存 / 本地 SSD</td><td>用于承载并发连接、持久化会话与离线消息</td></tr>
    </tbody>
  </table>
</div>

<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>端口</th><th>协议 / 用途</th><th>默认状态</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>1883</code></td><td>MQTT over TCP</td><td>启用</td><td>支持 MQTT 3.1.1 与 5.0</td></tr>
      <tr><td><code>8883</code></td><td>MQTTS (TLS)</td><td>关闭</td><td>配置 TLS 证书与私钥后开启</td></tr>
      <tr><td><code>8083</code></td><td>WebSocket</td><td>启用</td><td>默认路径 <code>/mqtt</code></td></tr>
      <tr><td><code>8084</code></td><td>WSS (TLS)</td><td>关闭</td><td>默认路径 <code>/mqtt</code>，与 MQTTS 共用证书</td></tr>
      <tr><td><code>18081</code></td><td>管理控制台与 HTTP API</td><td>启用</td><td>含 Web 控制台、REST API v2、健康探针与 Prometheus <code>/metrics</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="qs-docker">方式一：Docker 一键体验</h2>
<p>项目根目录提供多阶段构建的 <code>Dockerfile</code>（基于 Eclipse Temurin 25），默认已配置低停顿垃圾回收与紧凑对象头参数：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>git clone https://github.com/lcwSeven/jmqx.git
cd jmqx
docker build -t jmqx:1.1.0 .

docker run --rm --name jmqx \\
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \\
  -e JMQX_JAVA_OPTS="-Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED -Djmqx.broker.host=0.0.0.0 -Djmqx.admin.panel.host=0.0.0.0" \\
  -v jmqx-data:/opt/jmqx/data \\
  jmqx:1.1.0</code></pre>
</div>
<p>控制台默认只监听回环地址，容器内需像上面一样显式设置 <code>-Djmqx.admin.panel.host=0.0.0.0</code>（镜像的默认 <code>JMQX_JAVA_OPTS</code> 已包含；一旦自行覆盖该变量，请记得带上）。</p>

<h2 id="qs-compose">方式二：Docker Compose 单机持久化部署</h2>
<p>如需挂载外部 <code>rules.yaml</code> 并持久化本地数据，可使用如下 <code>docker-compose.yml</code>（镜像自带 <code>HEALTHCHECK</code>；绑定宿主机目录前先 <code>mkdir -p data &amp;&amp; sudo chown -R 1000:1000 data</code>，镜像以 uid 1000 运行）：</p>
<div class="code-block">
  <div class="code-head"><span>docker-compose.yml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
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
      - ./data:/opt/jmqx/data          # 需对 uid 1000 可写
      - ./rules.yaml:/opt/jmqx/rules.yaml:ro</code></pre>
</div>

<h2 id="qs-jar">方式三：JDK 25 编译并运行 Fat JAR</h2>
<p>默认启动时，持久化会话、离线消息、保留消息与规则配置会自动保存在本地 <code>data/</code> 目录中，无需额外安装数据库：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 运行全量编译与单元测试
mvn -B clean test

# 2. 打包可执行 Fat JAR（产物位于 jmqx-app/target/jmqx-app.jar）
mvn -B -pl jmqx-app -am -DskipTests package

# 3. 使用推荐 JVM 参数启动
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

<h2 id="qs-dev">方式四：开发态快速启动</h2>
<p>仓库已在 <code>.mvn/jvm.config</code> 中预设好必要的 JDK 模块参数，本地调试可直接运行：</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>mvn -pl jmqx-app -am exec:java</code></pre>
</div>

<h2 id="qs-verify">启动核对清单与健康探针</h2>
<p>启动完成后（通常不到 1 秒），依次确认以下日志与 HTTP 端点：</p>
<ol>
  <li><code>JMQX started on ...:1883</code> — MQTT 监听端口已就绪。</li>
  <li><code>[ADMIN-PANEL] started at http://127.0.0.1:18081/admin/</code> — 管理控制台、API v2 与监控端点已就绪。</li>
  <li>通过无鉴权健康探针与 Prometheus 指标端点验证运行状态：</li>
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
  <p>浏览器打开 <code>http://127.0.0.1:18081/admin/</code>，即可查看集群概览、在线客户端、黑名单、认证与权限、数据桥接、<strong>SQL 规则引擎</strong> 与 <strong>节点运维</strong> 页面。管理员账号为 <code>admin</code>，密码在<strong>首次启动时随机生成</strong>并以 WARN 日志打印一次（启动命令加 <code>-Djmqx.admin.auth.password=...</code> 可自行指定，仅首次启动生效）。登录后浏览器只保存会话 token，不保存密码；生产环境请在控制台“修改密码”中换成自己的口令，并可通过 <code>jmqx.admin.panel.tls.enabled</code> 开启 HTTPS。</p>
</div>
`
  },
  {
    id: "connect-clients",
    group: "入门与快速开始",
    title: "客户端接入与 SDK 示例",
    breadcrumb: "入门与快速开始 / Connect Clients",
    lead: "通过 Mosquitto CLI、Java Eclipse Paho MQTTv5、Python paho-mqtt v2 以及浏览器/Node.js MQTT.js 快速验证 TCP 与 WebSocket 接入，并体验 MQTT 5.0 特性。",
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
<p>演示如何启用持久会话、Topic Alias、User Properties 与流量控制（Receive Maximum）：</p>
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
    lead: "JMQX 采用控制与接入分离的分布式架构：由少数高可靠的 Core 节点管理集群状态，由可弹性扩缩容的 Replicant 节点承接海量设备连接，并内置本地持久化与 SQL 规则引擎。",
    html: `
<h2 id="arch-adr">架构概览与设计原则</h2>
<p>JMQX 面向物联网开发者与运维团队，围绕“易于部署、高吞吐低延迟、弹性可扩展”三个目标设计：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>设计原则</th><th>给用户带来的价值</th></tr></thead>
    <tbody>
      <tr><td><strong>控制与接入分离</strong></td><td>集群状态协调与海量设备连接彼此解耦，扩容连接能力时无需扩大核心协调集群。</td></tr>
      <tr><td><strong>开箱即用的本地持久化</strong></td><td>离线消息、持久会话、保留消息、遗嘱消息与规则自动落盘保存，节点重启不丢失，无需依赖外部数据库。</td></tr>
      <tr><td><strong>高并发与稳定低延迟</strong></td><td>统一支持 MQTT 3.1.1 / 5.0 与 WebSocket，在大规模并发订阅与高频发布场景下保持平稳的响应延迟。</td></tr>
      <tr><td><strong>内置流式处理与桥接</strong></td><td>直接用 SQL 过滤、转换设备数据，并异步转发至 Kafka、关系型数据库、Webhook 或其他 MQTT 主题。</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-roles">节点角色：Core 与 Replicant</h2>
<figure class="doc-diagram">
  <div class="doc-diagram-scroll">
    <svg viewBox="0 0 880 540" role="img" aria-labelledby="jmqx-arch-zh-title">
      <title id="jmqx-arch-zh-title">JMQX Core 与 Replicant 集群架构图</title>
      <defs>
        <marker id="arch-zh-arrow-sky" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#7dd3fc"/>
        </marker>
        <marker id="arch-zh-arrow-cyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#38bdf8"/>
        </marker>
        <marker id="arch-zh-arrow-emerald" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#34d399"/>
        </marker>
      </defs>
      <g>
        <rect x="60" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="147.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">网联汽车</text>
        <text x="147.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>
        <rect x="255" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="342.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">工厂设备与传感器</text>
        <text x="342.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>
        <rect x="450" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="537.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">智能家居 &amp; 能源</text>
        <text x="537.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>
        <rect x="645" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="732.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">手机 App &amp; Web</text>
        <text x="732.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">WS / WSS (/mqtt)</text>
      </g>
      <g stroke="#7dd3fc" stroke-width="1.8" fill="none" marker-end="url(#arch-zh-arrow-sky)">
        <path d="M147.5 66 L245 108"/>
        <path d="M342.5 66 L375 108"/>
        <path d="M537.5 66 L505 108"/>
        <path d="M732.5 66 L635 108"/>
      </g>
      <rect x="130" y="110" width="620" height="48" rx="12" fill="#13223b" stroke="#7dd3fc" stroke-width="1.6"/>
      <text x="440" y="131" text-anchor="middle" fill="#f8fafc" font-size="13.5" font-weight="700">四层负载均衡器（HAProxy / Nginx / 云 NLB / K8s Service）</text>
      <text x="440" y="148" text-anchor="middle" fill="#7dd3fc" font-size="11">统一入口：MQTT 1883 · MQTTS 8883 · WS 8083 · WSS 8084</text>
      <g stroke="#7dd3fc" stroke-width="1.9" fill="none" marker-end="url(#arch-zh-arrow-sky)">
        <path d="M270 158 L170 218"/>
        <path d="M440 158 L440 218"/>
        <path d="M610 158 L710 218"/>
      </g>
      <rect x="36" y="184" width="808" height="132" rx="16" fill="rgba(56,189,248,0.06)" stroke="rgba(56,189,248,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="206" fill="#38bdf8" font-size="12" font-weight="700">Replicant 节点层（弹性接入工作节点 · 可按流量水平扩缩容）</text>
      <g>
        <rect x="72" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="170" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-1</text>
        <text x="170" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="170" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>
        <rect x="342" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="440" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-2</text>
        <text x="440" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="440" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>
        <rect x="612" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="710" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-N</text>
        <text x="710" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="710" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">随时横向新增 / 优雅排水缩容</text>
      </g>
      <g stroke="#38bdf8" stroke-width="2.2" fill="none" marker-start="url(#arch-zh-arrow-cyan)" marker-end="url(#arch-zh-arrow-cyan)">
        <line x1="274" y1="254" x2="336" y2="254"/>
        <line x1="544" y1="254" x2="606" y2="254"/>
      </g>
      <text x="305" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="575" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="440" y="306" text-anchor="middle" fill="#7dd3fc" font-size="11" font-weight="600">7900 端口 · 跨节点消息直连转发（不经过 Core，避免中心瓶颈）</text>
      <g stroke="#34d399" stroke-width="1.9" stroke-dasharray="5 4" fill="none" marker-start="url(#arch-zh-arrow-emerald)" marker-end="url(#arch-zh-arrow-emerald)">
        <line x1="170" y1="322" x2="170" y2="360"/>
        <line x1="440" y1="322" x2="440" y2="360"/>
        <line x1="710" y1="322" x2="710" y2="360"/>
      </g>
      <rect x="275" y="328" width="330" height="24" rx="12" fill="#0b1220" stroke="rgba(52,211,153,0.6)"/>
      <text x="440" y="344" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="700">7800 端口 · 同步路由表、SQL 规则与会话归属</text>
      <rect x="36" y="366" width="808" height="132" rx="16" fill="rgba(0,214,143,0.06)" stroke="rgba(0,214,143,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="388" fill="#34d399" font-size="12" font-weight="700">Core 节点层（集群大脑 · 推荐 3 或 5 个节点组成高可用多数派）</text>
      <g>
        <rect x="72" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="#00d68f" stroke-width="2"/>
        <text x="170" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-1 (Leader)</text>
        <text x="170" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">全局配置 · 规则 · 黑名单</text>
        <text x="170" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>
        <rect x="342" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="440" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-2 (Follower)</text>
        <text x="440" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">状态副本 · 参与投票容错</text>
        <text x="440" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>
        <rect x="612" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="710" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-3 (Follower)</text>
        <text x="710" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">状态副本 · 参与投票容错</text>
        <text x="710" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>
      </g>
      <g stroke="#34d399" stroke-width="2" fill="none" marker-start="url(#arch-zh-arrow-emerald)" marker-end="url(#arch-zh-arrow-emerald)">
        <line x1="274" y1="436" x2="336" y2="436"/>
        <line x1="544" y1="436" x2="606" y2="436"/>
      </g>
      <text x="305" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="575" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="440" y="488" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="600">17800 端口 · 集群状态共识与自动选主（3 节点可容忍 1 台宕机）</text>
      <g font-size="11" fill="#cbd5e1">
        <line x1="120" y1="521" x2="152" y2="521" stroke="#7dd3fc" stroke-width="2.2"/>
        <text x="160" y="525">客户端接入流量 (1883/8883/8083/8084)</text>
        <line x1="408" y1="521" x2="440" y2="521" stroke="#38bdf8" stroke-width="2.2"/>
        <text x="448" y="525">节点间消息直连 (7900)</text>
        <line x1="615" y1="521" x2="647" y2="521" stroke="#34d399" stroke-width="2.2" stroke-dasharray="5 4"/>
        <text x="655" y="525">状态同步与共识 (7800/17800)</text>
      </g>
    </svg>
  </div>
  <figcaption>JMQX Core + Replicant 分离架构：具体跨节点消息流转步骤与启动命令见 <a href="#deployment" style="color:#6ee7b7">多节点集群部署与 TLS 配置 →</a></figcaption>
</figure>
<h3>Core 节点（集群状态与协调）</h3>
<ul>
  <li>负责维护集群全局一致的状态，包括配置、规则、黑名单、节点成员、全局订阅关系、保留消息以及会话唯一性（同一 Client ID 在集群内自动踢出旧连接）。</li>
  <li>生产环境通常部署 <strong>3 个或 5 个</strong> Core 节点组成多数派容错组，确保单节点故障时集群仍可正常协调。</li>
  <li>将路由变更实时同步给所有 Replicant 节点，让设备消息转发始终保持高效。</li>
</ul>
<h3>Replicant 节点（可弹性扩容的连接工作节点）</h3>
<ul>
  <li>专门承接设备的 MQTT / MQTTS / WebSocket / WSS 长连接，并在本地保存一份只读的全局路由副本。</li>
  <li>当消息需要发往另一台节点上的订阅者时，Replicant 会<strong>直接与目标节点通信</strong>转发消息，<strong>不绕行 Core 节点</strong>，避免核心节点成为流量瓶颈。</li>
  <li>无复杂状态协调负担，可在业务高峰期按需横向增加实例，低谷期平滑缩容。</li>
</ul>

<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>部署形态</th><th>节点组成</th><th>适用场景</th></tr></thead>
    <tbody>
      <tr><td><strong>单机模式</strong></td><td>1 个 Core 节点（兼接客户端）</td><td>本地开发、测试验证、边缘网关或中小规模接入</td></tr>
      <tr><td><strong>小型高可用集群</strong></td><td>3 个 Core 节点（兼接客户端）</td><td>需要节点容错、但总连接规模适中的生产环境</td></tr>
      <tr><td><strong>大型弹性集群</strong></td><td>3 或 5 个 Core + N 个 Replicant</td><td>海量设备长连接、高扇出广播、需要按流量弹性扩容的云端平台</td></tr>
    </tbody>
  </table>
</div>

<h2 id="arch-hotpath">端到端消息流转</h2>
<p>从设备接入到数据落地外部系统，一条消息在 JMQX 中依次经过以下阶段：</p>
<ol>
  <li><strong>连接与认证（Connect &amp; Authenticate）</strong>：设备通过 TCP、TLS、WebSocket 或 WSS 建立连接。JMQX 先执行黑名单与连接速率限制检查，再通过配置的认证链（内置数据库、Redis、HTTP 等）校验身份，并在集群内注册会话（如存在同 Client ID 旧连接则自动接管）。</li>
  <li><strong>发布与鉴权（Publish &amp; Authorize）</strong>：设备发布消息（支持 MQTT 5.0 Topic Alias 缩短报文）。JMQX 按客户端与 IP 执行限流，并校验该客户端对目标主题的发布权限。</li>
  <li><strong>SQL 规则评估（Evaluate SQL Rules）</strong>：命中主题过滤条件的 SQL 规则会实时筛选、提取或转换消息内容，与正常消息投递并行执行，不会阻塞客户端收发。</li>
  <li><strong>投递给订阅者（Deliver to Subscribers）</strong>：JMQX 匹配精确、通配符与共享订阅（<code>$share</code>），本地订阅者直接推送，远端订阅者跨节点直连转发；对于离线的持久会话，消息会按 QoS 与消息过期时间暂存，待重连后按 <code>Receive Maximum</code> 流量控制补发。</li>
  <li><strong>转发至外部系统（Forward to External Systems）</strong>：SQL 规则命中的动作会以异步微批方式投递到 Kafka、JDBC 数据库、HTTP Webhook 或重发布主题，与设备收发链路相互隔离，外部系统变慢或短暂中断不会拖垮消息代理。</li>
</ol>

<h2 id="arch-modules">水平扩容、故障容错与平滑升级</h2>
<h3>水平扩容</h3>
<p>当连接数、TLS 握手压力或消息扇出流量增长时，只需在四层负载均衡器（TCP / WebSocket）后方新增 <strong>Replicant</strong> 节点（或通过 Kubernetes HPA 自动扩容）。新节点启动后会自动发现集群、同步当前路由视图，并在 <code>/readyz</code> 就绪后开始承接新设备连接。</p>

<h3>节点故障容错</h3>
<ul>
  <li><strong>Replicant 节点故障</strong>：集群其余节点与 Core 状态不受影响；负载均衡器摘除故障实例后，设备会自动重连至健康节点，持久会话状态可平滑恢复。</li>
  <li><strong>Core 节点故障</strong>：3 节点 Core 集群可容忍 1 台宕机，5 节点可容忍 2 台宕机；存活多数派会自动完成主节点重新选举，保证全局配置、规则与会话一致性。</li>
  <li><strong>外部系统故障</strong>：规则动作的批量缓冲与隔离投递机制可吸收下游数据库、Kafka 或 Webhook 的短暂抖动，避免影响核心 MQTT 通信。</li>
</ul>

<h3>平滑滚动升级</h3>
<p>升级节点前，可通过管理控制台的<strong>节点运维</strong>页面或 REST API 触发<strong>优雅排水（Graceful Drain）</strong>：节点会先将 <code>/readyz</code> 标记为未就绪，让负载均衡器停止分配新连接，再按设定速率逐步断开存量连接，引导设备分散重连，避免重连风暴，实现业务无感升级。</p>
`
  }
];
