---
sidebar_position: 2
title: "TLS 与负载均衡"
description: "为 MQTTS (8883)、WSS (8084) 和管理控制台 (18081) 配置服务端 TLS，掌握 PEM/PKCS#8 证书生成与校验方法，并部署生产级 HAProxy 与 Nginx 四层/WebSocket 负载均衡。"
---

# TLS 与负载均衡

## 1. 解决什么问题

生产环境中，物联网设备与 Web 客户端往往经由不可信网络接入，而后端的 Replicant 节点则会持续扩缩容、滚动重启与排水。要同时兼顾安全与高可用，需要两层能力协同工作：

1. **传输层加密（TLS）**：保护 MQTTS（`8883`）、WSS（`8084`）及管理控制台 HTTPS（`18081`）链路中的认证凭据、消息载荷与管理会话。
2. **面向长连接的负载均衡**：将数万级长连接 TCP 与 WebSocket 均匀分发到健康的 Replicant 节点，基于 `GET /readyz` 及时摘除处于排水状态的节点，并避免短超时断开引发重连风暴。

## 2. 内部机制

### 2.1 Broker 共享 TLS 与管理控制台独立 TLS

JMQX 内部维护两个相互独立的 `SslContext`：

- **Broker 数据面（`TlsSslContextProvider`）**：MQTTS（`8883`）与 WSS（`8084`）共享 `jmqx.broker.tls.*` 配置块。`certChainFile` 与 `privateKeyFile` 均需为 PEM 格式，并支持通过 `privateKeyPassword` 解密带密码的 PKCS#8 私钥。
- **管理控制面（`AdminPanelServer`）**：`18081` 端口使用独立的 `jmqx.admin.panel.tls.*` 配置块，底层采用 Netty `SslProvider.JDK`。

:::warning[管理控制台必须使用无密码 PKCS#8 私钥]
当前实现中，`AdminPanelServer` 直接调用 `SslContextBuilder.forServer(certChain, privateKey)` 而未传入 `privateKeyPassword`。因此为 `jmqx.admin.panel.tls.privateKeyFile` 准备私钥时必须使用未加密的 PKCS#8 格式（`-nocrypt`），并将文件权限收紧为 `0600`（属主为 `jmqx`）。
:::

### 2.2 负载均衡 TLS 卸载 vs. TLS 透传

```mermaid
flowchart LR
  subgraph Term["方案 A：在负载均衡器卸载 TLS"]
    C1["MQTT / WSS 客户端"] -->|"TLS (8883 / 8084)"| LB1["HAProxy / Nginx<br/>(托管证书)"]
    LB1 -->|"内网 TCP / WS (1883 / 8083)"| J1["JMQX Replicant<br/>(私网 VPC)"]
  end

  subgraph Pass["方案 B：TLS 透传至 JMQX"]
    C2["MQTT / WSS 客户端"] -->|"TLS (8883 / 8084)"| LB2["HAProxy / Nginx<br/>(TCP 透传)"]
    LB2 -->|"端到端 TLS (8883 / 8084)"| J2["JMQX Replicant<br/>(托管证书)"]
  end
```

| 对比维度 | 负载均衡器卸载 TLS | TLS 透传至 JMQX |
| --- | --- | --- |
| 证书轮换 | 集中在一处（LB / Ingress / ACME） | 需分发至每个 JMQX 节点 |
| Broker CPU 开销 | 更低（LB 承担握手计算） | 更高（JVM 处理 TLS 握手） |
| 端到端加密 | 依赖私网信任或再加密 | 加密直达 Broker 套接字 |
| 健康检查 | 同样探测 `:18081/readyz` | 同样探测 `:18081/readyz` |
| 适用场景 | 云上 L4/L7 入口与托管证书 | 零信任网络 / 强合规边缘链路 |

## 3. 证书准备、TLS 配置与负载均衡示例

### 3.1 生成与转换证书（PEM + PKCS#8）

Netty 的 `SslContextBuilder` 要求提供 PEM 证书链（叶子证书在前，中间证书在后）以及 **PKCS#8** 格式私钥（文件头为 `-----BEGIN PRIVATE KEY-----`）。

```bash title="生成 EC P-256 自签 CA 与服务端证书（开发/内网测试）"
mkdir -p /etc/jmqx/certs && cd /etc/jmqx/certs

# 1. 创建本地 CA
openssl ecparam -name prime256v1 -genkey -noout -out ca-key.pem
openssl req -x509 -new -nodes -key ca-key.pem -sha256 -days 3650 \
  -subj "/CN=JMQX Internal CA" -out ca.pem

# 2. 生成服务端私钥（未加密 PKCS#8）与 CSR
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out privkey.pem
openssl req -new -key privkey.pem -subj "/CN=mqtt.example.com" -out server.csr

# 3. 写入匹配客户端 DNS/IP 的 SAN 并签发
cat > san.ext <<'EOF'
subjectAltName=DNS:mqtt.example.com,DNS:*.mqtt.example.com,IP:127.0.0.1,IP:10.0.0.21
extendedKeyUsage=serverAuth
EOF
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca-key.pem -CAcreateserial \
  -out server.pem -days 397 -sha256 -extfile san.ext

# 4. 拼接 fullchain.pem（叶子证书在前）并锁定权限
cat server.pem ca.pem > fullchain.pem
chmod 600 privkey.pem
chmod 644 fullchain.pem ca.pem
```

如果 CA 签发的是传统 PKCS#1 RSA 私钥（`-----BEGIN RSA PRIVATE KEY-----`）或 SEC1 EC 私钥（`-----BEGIN EC PRIVATE KEY-----`），请先转换为 PKCS#8：

```bash title="将传统私钥转换为未加密 PKCS#8"
openssl pkcs8 -topk8 -inform PEM -outform PEM -nocrypt \
  -in server-legacy.key -out /etc/jmqx/certs/privkey.pem
chmod 600 /etc/jmqx/certs/privkey.pem
```

确认私钥头格式：

```bash
head -n 1 /etc/jmqx/certs/privkey.pem
# -----BEGIN PRIVATE KEY-----
```

### 3.2 开启 MQTTS（`8883`）、WSS（`8084`）与控制台 HTTPS（`18081`）

在 `config/broker.yaml`（或覆盖文件 `jmqx.yaml`）中配置 Broker 监听器：

```yaml title="config/broker.yaml（TLS 片段）"
jmqx:
  broker:
    # MQTTS (TCP + TLS)
    mqtts:
      enabled: true
      host: 0.0.0.0
      port: 8883
    # WSS (WebSocket + TLS)
    wss:
      enabled: true
      host: 0.0.0.0
      port: 8084
      path: /mqtt
    # MQTTS 与 WSS 共享的证书与私钥
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""
```

在 `config/admin.yaml` 中为嵌入式管理控制台与 API v2 开启 HTTPS：

```yaml title="config/admin.yaml（TLS 片段）"
jmqx:
  admin:
    panel:
      enabled: true
      host: 0.0.0.0
      port: 18081
      basePath: /admin
      tls:
        enabled: true
        certChainFile: /etc/jmqx/certs/fullchain.pem
        privateKeyFile: /etc/jmqx/certs/privkey.pem
```

重启 JMQX 后依次验证三个 TLS 端口：

```bash title="验证 TLS 握手与 MQTTS 发布"
# 1. 检查 MQTTS 证书链与协商版本
openssl s_client -connect 127.0.0.1:8883 -servername mqtt.example.com \
  -CAfile /etc/jmqx/certs/ca.pem </dev/null

# 2. 使用 CA 证书验证 MQTTS 消息发布
mosquitto_pub -h mqtt.example.com -p 8883 -V mqttv5 \
  --cafile /etc/jmqx/certs/ca.pem \
  -t 'tls/verify' -m 'encrypted-ok'

# 3. 检查 WSS 端口 TLS 握手
openssl s_client -connect 127.0.0.1:8084 -servername mqtt.example.com \
  -CAfile /etc/jmqx/certs/ca.pem </dev/null

# 4. 检查管理控制台 HTTPS 就绪探针
curl --cacert /etc/jmqx/certs/ca.pem https://127.0.0.1:18081/readyz
```

### 3.3 生产 HAProxy 配置（四层 TCP + 健康检查）

HAProxy 非常适合长连接 MQTT 流量：`mode tcp` 实现零协议缓冲转发，`timeout tunnel 3600s` 保持空闲保活连接，主动 HTTP 探测 `:18081/readyz` 可在节点进入排水状态（返回 `HTTP 503 DRAINING`）时立即摘除流量：

```haproxy title="/etc/haproxy/haproxy.cfg"
global
  log /dev/log local0
  maxconn 500000
  nbthread 4
  tune.ssl.default-dh-param 2048

defaults
  log global
  mode tcp
  option tcplog
  option dontlognull
  timeout connect 5s
  timeout client 3600s
  timeout server 3600s
  timeout tunnel 3600s
  retries 2

# 明文 MQTT (1883)
frontend ft_mqtt
  bind *:1883
  default_backend bk_jmqx_mqtt

backend bk_jmqx_mqtt
  balance leastconn
  option httpchk GET /readyz
  http-check expect status 200
  default-server inter 3s fall 2 rise 2 maxconn 100000
  server rep1 10.0.0.21:1883 check port 18081
  server rep2 10.0.0.22:1883 check port 18081
  server rep3 10.0.0.23:1883 check port 18081

# MQTTS (8883) —— TLS 透传至 JMQX
frontend ft_mqtts_passthrough
  bind *:8883
  default_backend bk_jmqx_mqtts

backend bk_jmqx_mqtts
  balance leastconn
  option httpchk GET /readyz
  http-check expect status 200
  default-server inter 3s fall 2 rise 2 maxconn 100000
  server rep1 10.0.0.21:8883 check port 18081
  server rep2 10.0.0.22:8883 check port 18081
  server rep3 10.0.0.23:8883 check port 18081

# 可选替代方案：在 HAProxy 上卸载 TLS
# frontend ft_mqtts_terminated
#   bind *:8883 ssl crt /etc/haproxy/certs/jmqx-combined.pem alpn mqtt
#   default_backend bk_jmqx_mqtt

# MQTT over WebSocket (8083)
frontend ft_mqtt_ws
  bind *:8083
  default_backend bk_jmqx_ws

backend bk_jmqx_ws
  balance leastconn
  option httpchk GET /readyz
  http-check expect status 200
  default-server inter 3s fall 2 rise 2 maxconn 50000
  server rep1 10.0.0.21:8083 check port 18081
  server rep2 10.0.0.22:8083 check port 18081
  server rep3 10.0.0.23:8083 check port 18081

# HAProxy 状态页（仅限本机访问）
listen stats
  bind 127.0.0.1:8404
  mode http
  stats enable
  stats uri /stats
```

校验并热重载 HAProxy：

```bash
sudo haproxy -c -f /etc/haproxy/haproxy.cfg && sudo systemctl reload haproxy
```

:::tip[控制台开启 HTTPS 时的健康检查参数]
如果 `18081` 已开启 TLS（`jmqx.admin.panel.tls.enabled: true`），请在 HAProxy 每条 `server` 行末尾追加 `check-ssl verify none`（或 `verify required ca-file /etc/jmqx/certs/ca.pem`），使 `/readyz` 探针通过 HTTPS 发起请求。
:::

### 3.4 生产 Nginx 配置（`stream {}` 四层 + WebSocket `/mqtt`）

使用 Nginx 的 `stream {}` 处理 MQTT/MQTTS 四层转发，使用 `http {}` 配合 `Upgrade` / `Connection` 请求头代理 WebSocket（`/mqtt`）：

```nginx title="/etc/nginx/nginx.conf（核心片段）"
worker_processes auto;
worker_rlimit_nofile 2097152;

events {
  worker_connections 65536;
  multi_accept on;
}

# 四层 TCP 负载均衡：MQTT (1883) 与 MQTTS (8883)
stream {
  upstream jmqx_mqtt_tcp {
    least_conn;
    server 10.0.0.21:1883 max_fails=2 fail_timeout=10s;
    server 10.0.0.22:1883 max_fails=2 fail_timeout=10s;
    server 10.0.0.23:1883 max_fails=2 fail_timeout=10s;
  }

  upstream jmqx_mqtts_tcp {
    least_conn;
    server 10.0.0.21:8883 max_fails=2 fail_timeout=10s;
    server 10.0.0.22:8883 max_fails=2 fail_timeout=10s;
    server 10.0.0.23:8883 max_fails=2 fail_timeout=10s;
  }

  server {
    listen 1883;
    proxy_connect_timeout 5s;
    proxy_timeout 3600s;
    proxy_pass jmqx_mqtt_tcp;
  }

  # TLS 透传至 JMQX MQTTS 端口
  server {
    listen 8883;
    proxy_connect_timeout 5s;
    proxy_timeout 3600s;
    proxy_pass jmqx_mqtts_tcp;
  }

  # 可选替代方案：在 Nginx 上卸载 TLS（取消注释并替换上方透传块）
  # server {
  #   listen 8883 ssl;
  #   ssl_certificate /etc/jmqx/certs/fullchain.pem;
  #   ssl_certificate_key /etc/jmqx/certs/privkey.pem;
  #   ssl_protocols TLSv1.2 TLSv1.3;
  #   proxy_connect_timeout 5s;
  #   proxy_timeout 3600s;
  #   proxy_pass jmqx_mqtt_tcp;
  # }
}

# 七层 HTTP/HTTPS 反向代理：MQTT over WebSocket (/mqtt)
http {
  map $http_upgrade $connection_upgrade {
    default upgrade;
    ''      close;
  }

  upstream jmqx_ws {
    least_conn;
    server 10.0.0.21:8083 max_fails=2 fail_timeout=10s;
    server 10.0.0.22:8083 max_fails=2 fail_timeout=10s;
    server 10.0.0.23:8083 max_fails=2 fail_timeout=10s;
  }

  server {
    listen 8084 ssl;
    server_name mqtt.example.com;

    ssl_certificate /etc/jmqx/certs/fullchain.pem;
    ssl_certificate_key /etc/jmqx/certs/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;

    location /mqtt {
      proxy_pass http://jmqx_ws;
      proxy_http_version 1.1;
      proxy_set_header Upgrade $http_upgrade;
      proxy_set_header Connection $connection_upgrade;
      proxy_set_header Host $host;
      proxy_set_header X-Real-IP $remote_addr;
      proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
      proxy_read_timeout 3600s;
      proxy_send_timeout 3600s;
      proxy_buffering off;
    }
  }
}
```

校验并热重载 Nginx：

```bash
sudo nginx -t && sudo systemctl reload nginx
```

## 4. 关键参数与指标

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `jmqx.broker.mqtts.enabled` / `port` | `false` / `8883` | 开启 MQTT over TLS 监听 |
| `jmqx.broker.wss.enabled` / `port` / `path` | `false` / `8084` / `/mqtt` | 开启 MQTT over WSS 监听 |
| `jmqx.broker.tls.certChainFile` | `""` | MQTTS 与 WSS 共享的 PEM 证书链路径 |
| `jmqx.broker.tls.privateKeyFile` | `""` | MQTTS 与 WSS 共享的 PKCS#8 私钥路径 |
| `jmqx.broker.tls.privateKeyPassword` | `""` | 可选，用于解密带密码的 Broker PKCS#8 私钥 |
| `jmqx.admin.panel.tls.enabled` | `false` | 开启管理控制台与 API v2（`18081`）HTTPS |
| `jmqx.admin.panel.tls.certChainFile` | `""` | `18081` 端口 PEM 证书链路径 |
| `jmqx.admin.panel.tls.privateKeyFile` | `""` | `18081` 端口**未加密** PKCS#8 私钥路径 |
| `jmqx.broker.readerIdleSeconds` | `120` | 确保 LB `timeout tunnel` / `proxy_timeout` 大于客户端保活间隔的 1.5 倍 |

可结合 `18081` 端口的 `/metrics` 与负载均衡器状态页面持续观测活跃连接数、TLS 入口饱和度与节点排水状态（详见 [可观测性与追踪](./observability-and-tracing.md)）。

## 5. 限制与常见陷阱

- **仅支持服务端 TLS 加密（尚未实现 mTLS 双向认证与 CN 鉴权）**：JMQX 当前支持 MQTTS、WSS 与管理控制台的服务端 TLS 加密；客户端证书双向认证（mTLS）以及从证书 Common Name（`CN`）提取身份用于 MQTT 鉴权的能力**尚未实现**。请在 TLS 加密隧道内配合用户名/密码、JWT 或 HTTP/Webhook 鉴权使用。
- **开源版 Nginx `stream {}` 不支持主动 HTTP 健康检查**：不同于 HAProxy（`option httpchk GET /readyz`），开源版 Nginx 仅支持被动 TCP 失败摘除（`max_fails`）。如需在滚动排水时自动基于 `:18081/readyz` 秒级切流，优先选用 HAProxy、支持 HTTP 健康探测的云 NLB 或 Kubernetes Service。
- **WebSocket 路径匹配**：`websocket.path` 与 `wss.path` 默认均为 `/mqtt`，请勿在反向代理中误删或改写该路径。
- **避免使用过短的代理超时**：默认的 60 秒空闲超时会在客户端发送下一次心跳前断开连接。务必将 HAProxy 的 `timeout tunnel` 及 Nginx 的 `proxy_timeout` / `proxy_read_timeout` 设为 `3600s` 及以上。
- **证书轮换需滚动重启**：替换磁盘上的证书文件不会热更新 Netty `SslContext`。请按照 [Kubernetes 与 Helm 部署](./kubernetes-and-helm.md) 或 [多节点集群部署](./cluster-deployment.md) 中的优雅排水流程逐台滚动重启。

## 相关文档

- [多节点集群部署](./cluster-deployment.md)
- [Kubernetes 与 Helm 部署](./kubernetes-and-helm.md)
- [管理控制台运维](./admin-console.md)
- [可观测性与追踪](./observability-and-tracing.md)
- [配置参考](../best-practices/configuration-reference.md)
