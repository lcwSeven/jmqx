export const SECURITY_CHAPTERS = [
  {
    id: "authn",
    group: "安全与访问控制",
    title: "连接认证（Authentication）",
    breadcrumb: "安全与访问控制 / Authentication",
    lead: "JMQX 支持按顺序执行的认证链，可组合内置用户库、Redis、MySQL、PostgreSQL 与外部 HTTP 服务。内置内存缓存与异步并发保护机制可在海量设备重连风暴下保护后端数据库与接口稳定。",
    source: "jmqx-app/src/main/resources/config/security-auth.yaml",
    html: `
<h2 id="auth-pipeline">认证执行流程与保护机制</h2>
<p>客户端发起 MQTT <code>CONNECT</code> 时，JMQX 会按以下顺序完成身份校验：</p>
<ol>
  <li><strong>黑名单优先拦截</strong>：在执行任何认证源前，先检查 <code>clientId</code> 与客户端 IP 是否命中黑名单；命中则立即拒绝连接，不消耗后端资源。</li>
  <li><strong>内存认证缓存</strong>：默认启用内存缓存（容量上限 <code>200,000</code> 条，TTL 由 <code>jmqx.auth.cacheMillis</code> 控制，默认 <code>60000</code> ms），同时缓存成功与失败结果，大幅降低设备批量重连时对外部数据库或 HTTP 服务的冲击。</li>
  <li><strong>异步并发保护</strong>：缓存未命中时，外部认证请求会异步执行并受并发上限保护（默认最多 <code>256</code> 个并发外部查询）。即使后端数据库或 HTTP 服务变慢，也不会阻塞已建立的 MQTT 连接。</li>
  <li><strong>认证链顺序评估</strong>：按 <code>jmqx.auth.chain</code>（逗号分隔）依次调用各认证源：
    <ul>
      <li>某一步返回<strong>允许</strong>：立即放行连接。</li>
      <li>某一步返回<strong>拒绝</strong>（例如账号存在但密码错误）：立即拒绝，不再尝试后续认证源。</li>
      <li>某一步返回<strong>未找到</strong>（例如该库中无此账号）：继续尝试链中的下一个认证源。</li>
      <li>所有认证源均未找到：默认拒绝连接。</li>
    </ul>
  </li>
</ol>
<div class="callout note">
  <strong class="callout-title">默认行为与推荐顺序</strong>
  <p>当 <code>jmqx.auth.chain</code> 留空（<code>""</code>）时，表示未启用任何认证源，所有连接默认放行。生产环境建议开启至少一个认证源，并将<strong>命中率高、延迟低</strong>的源排在前面（如 <code>built_in_database,redis,http</code>）。</p>
</div>

<h2 id="auth-builtin">内置用户库（<code>built_in_database</code>）</h2>
<p>内置用户库数据持久化保存在 JMQX 集群内部并自动同步到各节点，适合中小型设备规模、管理账号或网关凭据。你可以在管理控制台的「用户管理」页面手动新增、修改或批量导入用户。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username 或 clientId
      passwordHashAlgorithm: sha256  # plain / md5 / sha / sha256 / sha512 / bcrypt
      saltPosition: suffix           # disable / prefix / suffix</code></pre>
</div>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>accountType</code></td><td><code>username</code></td><td>使用 MQTT <code>username</code> 或 <code>clientId</code> 作为登录账号。</td></tr>
      <tr><td><code>passwordHashAlgorithm</code></td><td><code>sha256</code></td><td>密码哈希算法。<code>plain</code>、<code>md5</code>、<code>sha</code>、<code>sha256</code>、<code>sha512</code> 校验开销低；<code>bcrypt</code> 安全性更高，适合高敏感账号。</td></tr>
      <tr><td><code>saltPosition</code></td><td><code>suffix</code></td><td>加盐拼接方式：不加盐（<code>disable</code>）、前置（<code>prefix</code>）或后置（<code>suffix</code>）。</td></tr>
    </tbody>
  </table>
</div>

<h2 id="auth-redis">Redis 认证（<code>redis</code>）</h2>
<p>JMQX 会复用与 Redis 之间的长连接，避免高频建连开销。认证时按 <code>{keyPrefix}:{username}</code> 读取期望密码并与客户端提交的密码比对。若键不存在则返回“未找到”（继续评估链中的下一个源）；若密码不匹配或 Redis 访问超时/异常则返回“拒绝”。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: redis
    cacheMillis: 60000
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:auth
      timeoutMs: 2000</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>Redis 数据示例</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 键格式：{keyPrefix}:{username}，值为期望密码
SET jmqx:auth:device-01 "secret-pass"
SET jmqx:auth:sensor-gate-02 "g8Kp!2vQ"</code></pre>
</div>

<h2 id="auth-db">MySQL / PostgreSQL 认证（<code>mysql</code> / <code>postgresql</code>）</h2>
<p>适合直接复用现有业务数据库中的设备或用户表。JMQX 内置数据库连接池，通过 <code>pool</code> 参数控制连接数与生命周期。<code>query</code> 必须包含一个 <code>?</code> 占位符（绑定为 <code>username</code>），并在结果集第一列返回用于比对的期望密码。</p>
<div class="code-block">
  <div class="code-head"><span>SQL 建表与示例数据</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>CREATE TABLE mqtt_user (
  username VARCHAR(128) PRIMARY KEY,
  password VARCHAR(255) NOT NULL
);

INSERT INTO mqtt_user (username, password) VALUES ('device-01', 'secret-pass');</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: mysql   # 或 postgresql
    cacheMillis: 60000
    mysql:
      url: jdbc:mysql://127.0.0.1:3306/jmqx
      user: root
      password: ""
      query: "SELECT password FROM mqtt_user WHERE username = ?"
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000
    postgresql:
      url: jdbc:postgresql://127.0.0.1:5432/jmqx
      user: postgres
      password: ""
      query: "SELECT password FROM mqtt_user WHERE username = ?"
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000</code></pre>
</div>
<div class="callout warning">
  <strong class="callout-title">查询比对说明</strong>
  <p>MySQL 与 PostgreSQL 认证源当前直接将 SQL 第一列返回的字符串与客户端提交的密码进行精确比对，未命中行时返回“未找到”并继续后续认证链；请务必在数据库侧启用最小权限只读账号，并做好内网隔离或 TLS 传输加密。</p>
</div>

<h2 id="auth-http">HTTP 外部认证与组合链（<code>http</code>）</h2>
<p>当你需要对接自有 IAM、OAuth 网关或设备注册中心时，可配置 HTTP Webhook 认证源。支持自定义请求方法（<code>POST</code> / <code>PUT</code> / <code>GET</code>）、请求头、TLS、JSON 请求体模板（支持 <code>\${clientId}</code>、<code>\${username}</code>、<code>\${password}</code>）、并发连接池与限流保护。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    # 推荐按“低延迟/高命中 → 外部服务”排序
    chain: built_in_database,redis,http
    cacheMillis: 60000
    http:
      method: POST
      url: http://127.0.0.1:8080/auth/check
      headers: "content-type: application/json"
      tlsEnabled: false
      bodyTemplate: |
        {
          "clientId": "\${clientId}",
          "username": "\${username}",
          "password": "\${password}"
        }
      poolSize: 4
      rateLimitPerSecond: 0     # 0 表示不限流；建议按后端承载能力设置
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2</code></pre>
</div>
<p>HTTP 认证接口返回值约定（不区分大小写）：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>认证结果</th><th>可接受的响应体示例</th><th>后续行为</th></tr></thead>
    <tbody>
      <tr><td><strong>允许</strong></td><td><code>{"allow":true}</code>、<code>allow</code> 或 <code>true</code></td><td>认证通过，允许连接。</td></tr>
      <tr><td><strong>未找到</strong></td><td><code>{"notFound":true}</code>、<code>{"not_found":true}</code>、<code>not_found</code> 或 <code>notfound</code></td><td>继续评估认证链中的下一个源。</td></tr>
      <tr><td><strong>拒绝</strong></td><td>其他任意响应、超时、网络错误或触发限流</td><td>立即拒绝连接。</td></tr>
    </tbody>
  </table>
</div>
<div class="callout note">
  <strong class="callout-title">大规模重连防护建议</strong>
  <p>在数万台设备同时上电或网络抖动恢复时，建议：合理增大 <code>jmqx.auth.cacheMillis</code>（例如 <code>60000</code>–<code>300000</code> ms），为外部 HTTP 源配置 <code>rateLimitPerSecond</code>，并在设备端增加随机重连退避（Jitter）。</p>
</div>
`
  },
  {
    id: "authz",
    group: "安全与访问控制",
    title: "发布订阅授权（ACL）与黑名单",
    breadcrumb: "安全与访问控制 / Authorization (ACL)",
    lead: "精细控制每个客户端允许或拒绝执行哪些主题的 PUBLISH 与 SUBSCRIBE 操作。支持本地规则文件、Redis 与 HTTP 回调，并可结合缓存 TTL 调优与全集群黑名单实现秒级异常设备阻断。",
    source: "jmqx-app/src/main/resources/config/security-acl.yaml",
    html: `
<h2 id="acl-pipeline">ACL 评估机制与缓存调优</h2>
<p>客户端每次发起 <code>PUBLISH</code> 或 <code>SUBSCRIBE</code> 操作时，JMQX 按以下规则决定是否放行：</p>
<ul>
  <li><strong>认证链顺序与兜底策略</strong>：按 <code>jmqx.acl.chain</code> 顺序依次检查，首个返回“允许”或“拒绝”的源立即生效；若全部返回“未找到”，则采用 <code>jmqx.acl.defaultAllow</code>（默认 <code>false</code>，遵循最小权限原则）。当 <code>jmqx.acl.chain</code> 留空（<code>""</code>）时，默认允许所有发布订阅。</li>
  <li><strong>超级用户放行</strong>：由内置用户库或管理员登录标记为超级用户（<code>superuser=true</code>）的会话直接跳过 ACL 校验。</li>
  <li><strong>内存缓存与异步并发保护</strong>：默认启用 ACL 内存缓存（容量上限 <code>500,000</code> 条，TTL 由 <code>jmqx.acl.cacheMillis</code> 控制，默认 <code>60000</code> ms）。缓存未命中时异步查询后端并受并发上限保护（默认 <code>512</code>），同时保持同一客户端的发布消息顺序。</li>
</ul>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>业务场景</th><th>建议 <code>cacheMillis</code></th><th>权衡说明</th></tr></thead>
    <tbody>
      <tr><td>常规生产环境</td><td><code>60000</code>（默认）</td><td>兼顾权限变更生效速度与外部数据库/HTTP 负载。</td></tr>
      <tr><td>权限频繁动态调整</td><td><code>5000</code> – <code>15000</code></td><td>权限回收更快，但会增加 Redis / HTTP 查询量。</td></tr>
      <tr><td>设备主题权限基本固定</td><td><code>300000</code> 或更高</td><td>最大化命中率，显著降低高频发布场景的后端压力。</td></tr>
    </tbody>
  </table>
</div>

<h2 id="acl-file">本地规则文件（<code>file</code>）</h2>
<p>零外部依赖，适合规则相对稳定、通过配置发布管理的环境。文件路径通过 <code>jmqx.acl.file.path</code> 指定（默认 <code>acl-rules.txt</code>）。规则按从上到下的顺序匹配，<strong>首条命中即生效</strong>。</p>
<p>每行格式为：<code>&lt;allow|deny&gt; &lt;publish|subscribe|*&gt; &lt;username|*&gt; &lt;topicFilter&gt;</code>。支持 <code>#</code> 注释，主题过滤器支持 MQTT 通配符 <code>+</code>（单层）和 <code>#</code>（多层），主题写成 <code>*</code> 时等价于 <code>#</code>。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  acl:
    chain: file
    defaultAllow: false
    cacheMillis: 60000
    file:
      path: acl-rules.txt</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>acl-rules.txt</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 允许设备上报自身遥测数据
allow publish device-01 sensors/device-01/#
# 允许业务服务订阅全部传感器的 data 主题
allow subscribe backend sensors/+/data
# 禁止普通客户端发布到系统主题
deny publish * $SYS/#
# 允许所有客户端订阅 public 下的公开主题
allow subscribe * public/#
# 允许网关对所有主题执行发布与订阅
allow * gateway-01 #</code></pre>
</div>
<div class="callout warning">
  <strong class="callout-title">关于主题占位符 <code>%c</code> 与 <code>%u</code> 的说明</strong>
  <p>在 MQTT ACL 设计中，常使用 <code>%c</code>（代表 <code>clientId</code>）与 <code>%u</code>（代表 <code>username</code>）动态限制“设备只能访问自己的主题”（如 <code>devices/%c/telemetry</code> 或 <code>users/%u/#</code>）。请注意：<strong>JMQX 当前内置的 <code>acl-rules.txt</code> 文件匹配器仅支持字面量与 <code>+</code> / <code>#</code> 通配符，暂不会自动替换 <code>%c</code> / <code>%u</code></strong>。如需按设备 ID 或用户名动态隔离主题权限，请使用下方的 <strong>Redis ACL</strong> 或 <strong>HTTP ACL</strong>（HTTP 请求体中会直接传入 <code>\${clientId}</code> 与 <code>\${username}</code>）。</p>
</div>

<h2 id="acl-redis">Redis ACL（<code>redis</code>）</h2>
<p>适合需要实时更新成千上万设备权限的场景。每次鉴权时，JMQX 会通过<strong>单次网络往返一次性拉取 6 个候选规则键</strong>，显著降低鉴权延迟。随后按从精确到通配的固定优先级匹配，键值为 <code>allow</code> / <code>true</code> / <code>1</code> 表示允许，<code>deny</code> / <code>false</code> / <code>0</code> 表示拒绝（不区分大小写）。未提供用户名时按 <code>anonymous</code> 处理。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  acl:
    chain: redis
    defaultAllow: false
    cacheMillis: 60000
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:acl
      timeoutMs: 2000</code></pre>
</div>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>优先级</th><th>Redis Key 模式</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td>1</td><td><code>{prefix}:{action}:{username}:{topic}</code></td><td>最精确：指定动作 + 用户名 + 主题</td></tr>
      <tr><td>2</td><td><code>{prefix}:{action}:{username}:*</code></td><td>指定动作 + 用户名 + 全部主题</td></tr>
      <tr><td>3</td><td><code>{prefix}:{action}:*:{topic}</code></td><td>指定动作 + 全部用户 + 指定主题</td></tr>
      <tr><td>4</td><td><code>{prefix}:{action}:*:*</code></td><td>指定动作的全局规则</td></tr>
      <tr><td>5</td><td><code>{prefix}:*:{username}:{topic}</code></td><td>全部动作 + 用户名 + 主题</td></tr>
      <tr><td>6</td><td><code>{prefix}:*:*:*</code></td><td>全局兜底规则</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>Redis CLI 示例</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 允许 device-01 发布到 sensors/room1/data
SET jmqx:acl:publish:device-01:sensors/room1/data allow
# 禁止 device-01 订阅任何主题
SET jmqx:acl:subscribe:device-01:* deny
# 全局允许订阅 public/status
SET jmqx:acl:subscribe:*:public/status allow</code></pre>
</div>

<h2 id="acl-http">HTTP ACL 配置（<code>http</code>）</h2>
<p>适合结合复杂业务规则（如多租户隔离、设备归属关系、动态 <code>%c</code> / <code>%u</code> 主题校验）的外部授权系统。JMQX 会向配置的 URL 发送 <code>POST</code> JSON 请求，支持占位符 <code>\${clientId}</code>、<code>\${username}</code>、<code>\${topic}</code> 与 <code>\${action}</code>（取值 <code>publish</code> 或 <code>subscribe</code>）。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  acl:
    chain: file,redis,http
    defaultAllow: false
    cacheMillis: 60000
    http:
      url: http://127.0.0.1:8080/acl/check
      timeoutMs: 2000
      bodyTemplate: |
        {
          "clientId": "\${clientId}",
          "username": "\${username}",
          "topic": "\${topic}",
          "action": "\${action}"
        }</code></pre>
</div>
<p>HTTP 授权接口返回值约定（不区分大小写）：</p>
<ul>
  <li><strong>允许</strong>：<code>{"allow":true}</code>、<code>allow</code> 或 <code>true</code></li>
  <li><strong>拒绝</strong>：<code>{"allow":false}</code>、<code>deny</code> 或 <code>false</code></li>
  <li><strong>未找到</strong>：其他响应体、网络失败或超时；会继续评估后续 ACL 源，全部未命中时由 <code>defaultAllow</code> 决定。</li>
</ul>

<h2 id="acl-blacklist">黑名单与集群即时阻断</h2>
<p>对于异常刷量、凭据泄露或已被淘汰的设备，可通过黑名单按 <code>clientId</code> 或客户端 <code>ip</code>（精确匹配）快速阻断。规则保存后会<strong>自动同步至全集群所有节点</strong>，立即断开命中的在线连接，并直接拒绝后续新建连接。</p>
<p>你可以在管理控制台的「黑名单」页面操作，也可以通过管理 API 自动化封禁与解封：</p>
<div class="code-block">
  <div class="code-head"><span>bash（黑名单管理 API 示例）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 查询当前黑名单
# 管理接口需要认证（HTTP Basic 或登录换取的 Bearer Token）；ADMIN_PASSWORD 为管理员口令
curl -s -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist

# 2. 按 clientId 拉黑设备（type 支持 clientId 或 ip）
curl -X POST -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \\
  -H "Content-Type: application/json" \\
  -d '{"type":"clientId","value":"rogue-device-01"}'

# 3. 按客户端 IP 拉黑
curl -X POST -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \\
  -H "Content-Type: application/json" \\
  -d '{"type":"ip","value":"203.0.113.42"}'

# 4. 解除黑名单（路径参数：{type}/{value}）
curl -X DELETE -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-01</code></pre>
</div>
<div class="callout note">
  <strong class="callout-title">提示</strong>
  <p>以上 API 调用需携带管理控制台认证凭证（具体地址、端口与令牌配置请参考部署配置）。黑名单仅做精确匹配，若需封禁整个网段，建议在负载均衡器或防火墙层协同拦截。</p>
</div>
`
  }
];
