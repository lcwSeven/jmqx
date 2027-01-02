export const SECURITY_CHAPTERS = [
  {
    id: "authn",
    group: "Security & Access Control",
    title: "Authentication",
    breadcrumb: "Security & Access Control / Authentication",
    lead: "JMQX provides an ordered authentication chain that combines the built-in user store, Redis, MySQL, PostgreSQL, and external HTTP webhooks. Built-in in-memory caching and concurrency protection shield your databases and APIs during mass device reconnects.",
    source: "jmqx-app/src/main/resources/config/security-auth.yaml",
    html: `
<h2 id="auth-pipeline">Execution Flow & Protection Mechanisms</h2>
<p>When a client sends an MQTT <code>CONNECT</code> packet, JMQX verifies its identity in the following order:</p>
<ol>
  <li><strong>Blacklist check first</strong>: Before calling any authentication backend, JMQX checks whether the <code>clientId</code> or client IP is blacklisted. Matches are rejected immediately without touching external services.</li>
  <li><strong>In-memory authentication cache</strong>: An in-memory cache is enabled by default (up to <code>200,000</code> entries, TTL controlled by <code>jmqx.auth.cacheMillis</code>, default <code>60000</code> ms). Both positive and negative results are cached to prevent reconnect storms from overwhelming external databases or HTTP servers.</li>
  <li><strong>Async concurrency protection</strong>: On a cache miss, external lookups run asynchronously with bounded concurrency (default max <code>256</code> concurrent requests). Even if a database or webhook slows down, active MQTT sessions remain responsive.</li>
  <li><strong>Ordered chain evaluation</strong>: Providers listed in <code>jmqx.auth.chain</code> (comma-separated) are evaluated sequentially:
    <ul>
      <li><strong>Allow</strong>: Stops immediately and accepts the connection.</li>
      <li><strong>Deny</strong> (for example, a matched user with a wrong password): Stops immediately and rejects the connection without falling through to later providers.</li>
      <li><strong>Not found</strong> (for example, the account does not exist in this backend): Continues to the next provider in the chain.</li>
      <li><strong>All providers return not found</strong>: Rejects the connection by default.</li>
    </ul>
  </li>
</ol>
<div class="callout note">
  <strong class="callout-title">Default Behavior & Recommended Ordering</strong>
  <p>Leaving <code>jmqx.auth.chain</code> empty (<code>""</code>) disables authentication and allows all connections. In production, enable at least one provider and place <strong>fastest / highest-hit-rate</strong> sources first (for example, <code>built_in_database,redis,http</code>).</p>
</div>

<h2 id="auth-builtin">Built-In Database (<code>built_in_database</code>)</h2>
<p>Built-in user records are stored persistently in JMQX and synchronized automatically across cluster nodes, making them ideal for small-to-medium device fleets, gateways, and operator credentials. Add, edit, or bulk-import users from the <strong>User Management</strong> page in the admin console.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username or clientId
      passwordHashAlgorithm: sha256  # plain / md5 / sha / sha256 / sha512 / bcrypt
      saltPosition: suffix           # disable / prefix / suffix</code></pre>
</div>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Setting</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>accountType</code></td><td><code>username</code></td><td>Uses either MQTT <code>username</code> or <code>clientId</code> as the account lookup key.</td></tr>
      <tr><td><code>passwordHashAlgorithm</code></td><td><code>sha256</code></td><td>Password hashing algorithm. <code>plain</code>, <code>md5</code>, <code>sha</code>, <code>sha256</code>, and <code>sha512</code> have low verification overhead; <code>bcrypt</code> offers stronger protection for sensitive accounts.</td></tr>
      <tr><td><code>saltPosition</code></td><td><code>suffix</code></td><td>Controls how the salt is combined with the password: <code>disable</code>, <code>prefix</code>, or <code>suffix</code>.</td></tr>
    </tbody>
  </table>
</div>

<h2 id="auth-redis">Redis Authentication (<code>redis</code>)</h2>
<p>JMQX reuses a persistent connection to Redis to avoid per-connect overhead during bursts. It reads the expected password from <code>{keyPrefix}:{username}</code> and compares it with the client password. A missing key returns <em>not found</em> (falling through to the next provider); a password mismatch, timeout, or Redis error returns <em>deny</em>.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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
  <div class="code-head"><span>Redis data example</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Key format: {keyPrefix}:{username}, value is the expected password
SET jmqx:auth:device-01 "secret-pass"
SET jmqx:auth:sensor-gate-02 "g8Kp!2vQ"</code></pre>
</div>

<h2 id="auth-db">MySQL / PostgreSQL Authentication (<code>mysql</code> / <code>postgresql</code>)</h2>
<p>Use an existing device or user table directly in MySQL or PostgreSQL. JMQX manages a built-in database connection pool configured under <code>pool</code>. Your <code>query</code> must include a single <code>?</code> placeholder (bound to <code>username</code>) and return the expected password in the first column.</p>
<div class="code-block">
  <div class="code-head"><span>SQL schema & sample row</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>CREATE TABLE mqtt_user (
  username VARCHAR(128) PRIMARY KEY,
  password VARCHAR(255) NOT NULL
);

INSERT INTO mqtt_user (username, password) VALUES ('device-01', 'secret-pass');</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    chain: mysql   # or postgresql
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
  <strong class="callout-title">Credential Comparison Note</strong>
  <p>The MySQL and PostgreSQL providers currently compare the exact string returned in column 1 against the password sent by the client. When no row matches, they return <em>not found</em> so later providers in the chain can still run. Use a least-privilege read-only database account over a private network or TLS.</p>
</div>

<h2 id="auth-http">External HTTP Authentication & Chaining (<code>http</code>)</h2>
<p>Integrate with your existing IAM, OAuth gateway, or device registry using an HTTP webhook. Supports custom HTTP methods (<code>POST</code> / <code>PUT</code> / <code>GET</code>), headers, TLS, JSON templates (<code>\${clientId}</code>, <code>\${username}</code>, <code>\${password}</code>), connection pooling, and rate limiting.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    # Order from fastest / highest-hit-rate source to external fallback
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
      rateLimitPerSecond: 0     # 0 disables rate limiting; tune to backend capacity
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2</code></pre>
</div>
<p>Accepted HTTP response payloads (case-insensitive):</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Decision</th><th>Accepted Response Bodies</th><th>Next Step</th></tr></thead>
    <tbody>
      <tr><td><strong>Allow</strong></td><td><code>{"allow":true}</code>, <code>allow</code>, or <code>true</code></td><td>Accepts the connection.</td></tr>
      <tr><td><strong>Not found</strong></td><td><code>{"notFound":true}</code>, <code>{"not_found":true}</code>, <code>not_found</code>, or <code>notfound</code></td><td>Continues to the next provider in the chain.</td></tr>
      <tr><td><strong>Deny</strong></td><td>Any other response, timeout, network error, or rate-limit rejection</td><td>Rejects the connection immediately.</td></tr>
    </tbody>
  </table>
</div>
<div class="callout note">
  <strong class="callout-title">Protecting Backends During Reconnect Storms</strong>
  <p>When tens of thousands of devices power on or reconnect after a network blip, increase <code>jmqx.auth.cacheMillis</code> (for example, <code>60000</code>–<code>300000</code> ms), set <code>rateLimitPerSecond</code> on your HTTP auth backend, and add randomized jitter to device reconnect timers.</p>
</div>
`
  },
  {
    id: "authz",
    group: "Security & Access Control",
    title: "Authorization (ACL) & Blacklist",
    breadcrumb: "Security & Access Control / Authorization (ACL)",
    lead: "Control which topics each client can PUBLISH or SUBSCRIBE to using local rule files, Redis, or HTTP webhooks. Combine cache TTL tuning with the cluster-wide Blacklist to revoke compromised devices instantly.",
    source: "jmqx-app/src/main/resources/config/security-acl.yaml",
    html: `
<h2 id="acl-pipeline">ACL Evaluation & Cache TTL Tuning</h2>
<p>Every MQTT <code>PUBLISH</code> and <code>SUBSCRIBE</code> operation is evaluated as follows:</p>
<ul>
  <li><strong>Ordered chain & fallback</strong>: Providers listed in <code>jmqx.acl.chain</code> run in order, stopping on the first <em>allow</em> or <em>deny</em>. If every provider returns <em>not found</em>, <code>jmqx.acl.defaultAllow</code> decides (default <code>false</code>, following least privilege). Leaving <code>jmqx.acl.chain</code> empty (<code>""</code>) allows all publish and subscribe operations.</li>
  <li><strong>Superuser bypass</strong>: Sessions marked <code>superuser=true</code> in the built-in user store or admin login bypass ACL checks directly.</li>
  <li><strong>In-memory cache & concurrency protection</strong>: Decisions are cached in memory by default (up to <code>500,000</code> entries, TTL set by <code>jmqx.acl.cacheMillis</code>, default <code>60000</code> ms). Cache misses run asynchronously with bounded concurrency (default max <code>512</code>) while preserving per-client publish ordering.</li>
</ul>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Workload</th><th>Suggested <code>cacheMillis</code></th><th>Trade-off</th></tr></thead>
    <tbody>
      <tr><td>General production</td><td><code>60000</code> (default)</td><td>Balanced freshness and low external backend load.</td></tr>
      <tr><td>Frequently changing permissions</td><td><code>5000</code> – <code>15000</code></td><td>Faster revocation at the cost of higher Redis / HTTP query volume.</td></tr>
      <tr><td>Mostly static device fleets</td><td><code>300000</code> or higher</td><td>Maximizes cache hit rate for high-throughput publishing.</td></tr>
    </tbody>
  </table>
</div>

<h2 id="acl-file">Local Rule File (<code>file</code>)</h2>
<p>Best when rules are stable and managed alongside your deployment config, with zero external dependencies. Set the path via <code>jmqx.acl.file.path</code> (default <code>acl-rules.txt</code>). Rules are evaluated from top to bottom; the <strong>first matching rule wins</strong>.</p>
<p>Each line uses the format <code>&lt;allow|deny&gt; &lt;publish|subscribe|*&gt; &lt;username|*&gt; &lt;topicFilter&gt;</code>. Lines starting with <code>#</code> are comments. Topic filters support MQTT wildcards <code>+</code> (single level) and <code>#</code> (multi-level); a topic filter of <code>*</code> is treated as <code>#</code>.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  acl:
    chain: file
    defaultAllow: false
    cacheMillis: 60000
    file:
      path: acl-rules.txt</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>acl-rules.txt</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Allow device-01 to publish its own telemetry
allow publish device-01 sensors/device-01/#
# Allow backend service to subscribe to all sensors' data topics
allow subscribe backend sensors/+/data
# Deny regular clients from publishing to system topics
deny publish * $SYS/#
# Allow all clients to subscribe under public/
allow subscribe * public/#
# Allow gateway-01 to publish and subscribe on all topics
allow * gateway-01 #</code></pre>
</div>
<div class="callout warning">
  <strong class="callout-title">Note on Topic Placeholders (<code>%c</code> and <code>%u</code>)</strong>
  <p>In MQTT ACL patterns, <code>%c</code> (for <code>clientId</code>) and <code>%u</code> (for <code>username</code>) are commonly used to isolate per-device topics such as <code>devices/%c/telemetry</code> or <code>users/%u/#</code>. <strong>JMQX's built-in <code>acl-rules.txt</code> matcher currently evaluates literal topic filters with <code>+</code> / <code>#</code> wildcards and does not dynamically expand <code>%c</code> or <code>%u</code>.</strong> For dynamic per-client or per-user topic isolation, use <strong>Redis ACL</strong> or the <strong>HTTP ACL webhook</strong> (which receives <code>\${clientId}</code> and <code>\${username}</code> in the request payload).</p>
</div>

<h2 id="acl-redis">Redis ACL (<code>redis</code>)</h2>
<p>Ideal for large fleets whose topic permissions change dynamically. For each check, JMQX fetches all 6 candidate rule keys in a <strong>single network round trip</strong> to keep latency low. Rules are evaluated in fixed precedence order from most specific to fallback. Accepted values (case-insensitive) are <code>allow</code> / <code>true</code> / <code>1</code> to permit and <code>deny</code> / <code>false</code> / <code>0</code> to deny. Missing usernames default to <code>anonymous</code>.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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
    <thead><tr><th>Priority</th><th>Redis Key Pattern</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td>1</td><td><code>{prefix}:{action}:{username}:{topic}</code></td><td>Most specific: exact action + user + topic</td></tr>
      <tr><td>2</td><td><code>{prefix}:{action}:{username}:*</code></td><td>Exact action + user + all topics</td></tr>
      <tr><td>3</td><td><code>{prefix}:{action}:*:{topic}</code></td><td>Exact action + all users + exact topic</td></tr>
      <tr><td>4</td><td><code>{prefix}:{action}:*:*</code></td><td>Global rule for a specific action</td></tr>
      <tr><td>5</td><td><code>{prefix}:*:{username}:{topic}</code></td><td>All actions + user + topic</td></tr>
      <tr><td>6</td><td><code>{prefix}:*:*:*</code></td><td>Global fallback rule</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>Redis CLI example</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Allow device-01 to publish to sensors/room1/data
SET jmqx:acl:publish:device-01:sensors/room1/data allow
# Deny device-01 from subscribing to any topic
SET jmqx:acl:subscribe:device-01:* deny
# Globally allow subscribing to public/status
SET jmqx:acl:subscribe:*:public/status allow</code></pre>
</div>

<h2 id="acl-http">HTTP ACL Configuration (<code>http</code>)</h2>
<p>Use an HTTP webhook for custom authorization logic such as multi-tenant isolation, device ownership checks, or dynamic <code>%c</code> / <code>%u</code> topic policies. JMQX sends a <code>POST</code> JSON request with template variables <code>\${clientId}</code>, <code>\${username}</code>, <code>\${topic}</code>, and <code>\${action}</code> (<code>publish</code> or <code>subscribe</code>).</p>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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
<p>Accepted HTTP response payloads (case-insensitive):</p>
<ul>
  <li><strong>Allow</strong>: <code>{"allow":true}</code>, <code>allow</code>, or <code>true</code></li>
  <li><strong>Deny</strong>: <code>{"allow":false}</code>, <code>deny</code>, or <code>false</code></li>
  <li><strong>Not found</strong>: Any other response, network error, or timeout; continues to the next provider or falls back to <code>defaultAllow</code>.</li>
</ul>

<h2 id="acl-blacklist">Blacklist & Cluster-Wide Blocking</h2>
<p>Block misbehaving, compromised, or decommissioned devices immediately by exact <code>clientId</code> or client <code>ip</code>. Every change is <strong>synchronized automatically across all cluster nodes</strong>, disconnects matching online sessions right away, and rejects new connection attempts.</p>
<p>Manage entries in the admin console's <strong>Blacklist</strong> page or automate blocking via the REST API:</p>
<div class="code-block">
  <div class="code-head"><span>bash (Blacklist API examples)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># 1. List current blacklist entries
# The admin API requires authentication (HTTP Basic or a Bearer token from the login endpoint); ADMIN_PASSWORD is the admin password
curl -s -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist

# 2. Block by clientId (type accepts "clientId" or "ip")
curl -X POST -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \\
  -H "Content-Type: application/json" \\
  -d '{"type":"clientId","value":"rogue-device-01"}'

# 3. Block by client IP
curl -X POST -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist \\
  -H "Content-Type: application/json" \\
  -d '{"type":"ip","value":"203.0.113.42"}'

# 4. Remove a blacklist entry (/api/v1/blacklist/{type}/{value})
curl -X DELETE -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v1/blacklist/clientId/rogue-device-01</code></pre>
</div>
<div class="callout note">
  <strong class="callout-title">Note</strong>
  <p>Include your admin console authentication credentials when calling these endpoints (confirm your host, port, and auth settings in your deployment config). Blacklist rules use exact matching; to block IP ranges/CIDRs, enforce them at your load balancer or firewall.</p>
</div>
`
  }
];
