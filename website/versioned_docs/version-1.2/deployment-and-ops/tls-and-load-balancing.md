---
sidebar_position: 2
title: "TLS & Load Balancing"
description: "Configure server-side TLS for MQTTS (8883), WSS (8084), and the Admin Console (18081), generate and validate PEM/PKCS#8 certificates, and deploy production HAProxy and Nginx L4/WebSocket load balancers."
---

# TLS & Load Balancing

## 1. What Problem It Solves

In production, IoT devices and web applications connect across untrusted networks while Replicant nodes scale up, restart, and drain behind a stable virtual endpoint. You need two complementary layers:

1. **Transport encryption (TLS)**: protect MQTT credentials, payloads, and Admin Console sessions in transit across MQTTS (`8883`), WSS (`8084`), and HTTPS (`18081`).
2. **Connection-aware load balancing**: spread tens of thousands of long-lived TCP and WebSocket connections evenly across healthy Replicant nodes, remove draining nodes immediately via `GET /readyz`, and avoid idle timeout drops that trigger reconnect storms.

## 2. Internal Mechanism

### 2.1 Shared Broker TLS vs. Admin Console TLS

JMQX builds two separate `SslContext` instances:

- **Broker data plane (`TlsSslContextProvider`)**: MQTTS (`8883`) and WSS (`8084`) share a single configuration block under `jmqx.broker.tls.*`. Both `certChainFile` and `privateKeyFile` must be PEM-encoded, and an optional `privateKeyPassword` is supported if the PKCS#8 key is encrypted.
- **Admin control plane (`AdminPanelServer`)**: port `18081` uses its own configuration block under `jmqx.admin.panel.tls.*`, backed by Netty's `SslProvider.JDK`.

:::warning[Admin Console Requires an Unencrypted PKCS#8 Key]
In the current implementation, `AdminPanelServer` passes `certChainFile` and `privateKeyFile` directly to `SslContextBuilder.forServer(certChain, privateKey)` without applying `privateKeyPassword`. Use an unencrypted PKCS#8 key (`-nocrypt`) for `jmqx.admin.panel.tls.privateKeyFile`, and restrict file permissions to `0600` owned by the `jmqx` OS user.
:::

### 2.2 TLS Termination vs. TLS Passthrough

```mermaid
flowchart LR
  subgraph Term["Option A: TLS Termination at LB"]
    C1["MQTT / WSS Client"] -->|"TLS (8883 / 8084)"| LB1["HAProxy / Nginx<br/>(Holds Certs)"]
    LB1 -->|"Plain TCP / WS (1883 / 8083)"| J1["JMQX Replicant<br/>(Private VPC)"]
  end

  subgraph Pass["Option B: TLS Passthrough to JMQX"]
    C2["MQTT / WSS Client"] -->|"TLS (8883 / 8084)"| LB2["HAProxy / Nginx<br/>(TCP Passthrough)"]
    LB2 -->|"End-to-End TLS (8883 / 8084)"| J2["JMQX Replicant<br/>(Holds Certs)"]
  end
```

| Dimension | TLS Termination at Load Balancer | TLS Passthrough to JMQX |
| --- | --- | --- |
| Certificate rotation | Single place (LB / Ingress / ACME) | Distributed to every JMQX node |
| Broker CPU overhead | Lower (LB offloads handshakes) | Higher (JVM handles TLS handshakes) |
| End-to-end encryption | Re-encrypt or trust private VPC hop | Encrypted all the way to the broker socket |
| Health checks | Same `GET /readyz` on `:18081` | Same `GET /readyz` on `:18081` |
| Typical choice | Cloud L4/L7 ingress & managed certs | Zero-trust networks / regulated edge links |

## 3. Certificates, Broker TLS & Load Balancer Configs

### 3.1 Generate & Convert Certificates (PEM + PKCS#8)

Netty's `SslContextBuilder` expects a PEM certificate chain (leaf first, followed by intermediates) and a **PKCS#8** private key (`-----BEGIN PRIVATE KEY-----`). If you have a traditional RSA/EC key or a dev self-signed cert, generate and convert it as follows:

```bash title="Generate EC P-256 CA + Server Cert (Development / Internal Testing)"
mkdir -p /etc/jmqx/certs && cd /etc/jmqx/certs

# 1. Create a local CA
openssl ecparam -name prime256v1 -genkey -noout -out ca-key.pem
openssl req -x509 -new -nodes -key ca-key.pem -sha256 -days 3650 \
  -subj "/CN=JMQX Internal CA" -out ca.pem

# 2. Generate server private key (PKCS#8, unencrypted) and CSR
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out privkey.pem
openssl req -new -key privkey.pem -subj "/CN=mqtt.example.com" -out server.csr

# 3. Sign with SAN entries matching client DNS/IPs
cat > san.ext <<'EOF'
subjectAltName=DNS:mqtt.example.com,DNS:*.mqtt.example.com,IP:127.0.0.1,IP:10.0.0.21
extendedKeyUsage=serverAuth
EOF
openssl x509 -req -in server.csr -CA ca.pem -CAkey ca-key.pem -CAcreateserial \
  -out server.pem -days 397 -sha256 -extfile san.ext

# 4. Build fullchain.pem (leaf first, then CA/intermediates) and lock down permissions
cat server.pem ca.pem > fullchain.pem
chmod 600 privkey.pem
chmod 644 fullchain.pem ca.pem
```

If your certificate authority supplied a traditional PKCS#1 RSA key (`-----BEGIN RSA PRIVATE KEY-----`) or SEC1 EC key (`-----BEGIN EC PRIVATE KEY-----`), convert it to PKCS#8 first:

```bash title="Convert an existing key to unencrypted PKCS#8"
openssl pkcs8 -topk8 -inform PEM -outform PEM -nocrypt \
  -in server-legacy.key -out /etc/jmqx/certs/privkey.pem
chmod 600 /etc/jmqx/certs/privkey.pem
```

Verify the key header:

```bash
head -n 1 /etc/jmqx/certs/privkey.pem
# -----BEGIN PRIVATE KEY-----
```

### 3.2 Enable MQTTS (`8883`), WSS (`8084`), and Admin HTTPS (`18081`)

Configure broker listeners in `config/broker.yaml` (or override them in `jmqx.yaml`):

```yaml title="config/broker.yaml (TLS excerpt)"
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
    # Shared certificate material for MQTTS and WSS
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""
```

Enable HTTPS for the embedded Admin Console and API v2 in `config/admin.yaml`:

```yaml title="config/admin.yaml (TLS excerpt)"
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

Restart JMQX and verify all three TLS listeners:

```bash title="Verify TLS handshake and MQTTS publish"
# 1. Inspect MQTTS certificate chain and TLS version
openssl s_client -connect 127.0.0.1:8883 -servername mqtt.example.com \
  -CAfile /etc/jmqx/certs/ca.pem </dev/null

# 2. Verify MQTTS publish against CA certificate
mosquitto_pub -h mqtt.example.com -p 8883 -V mqttv5 \
  --cafile /etc/jmqx/certs/ca.pem \
  -t 'tls/verify' -m 'encrypted-ok'

# 3. Verify WSS endpoint TLS handshake
openssl s_client -connect 127.0.0.1:8084 -servername mqtt.example.com \
  -CAfile /etc/jmqx/certs/ca.pem </dev/null

# 4. Verify Admin Console HTTPS health probe
curl --cacert /etc/jmqx/certs/ca.pem https://127.0.0.1:18081/readyz
```

### 3.3 Production HAProxy Configuration (L4 TCP + Health Checks)

HAProxy excels at long-lived MQTT connections because `mode tcp` forwards bytes with zero protocol buffering, `timeout tunnel 3600s` preserves idle keep-alive sockets, and active HTTP checks against `:18081/readyz` immediately take draining nodes (`HTTP 503 DRAINING`) out of rotation:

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

# Plaintext MQTT (1883)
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

# MQTTS (8883) — TLS Passthrough to JMQX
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

# Optional alternative: terminate TLS on HAProxy instead of passthrough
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

# HAProxy stats (internal only)
listen stats
  bind 127.0.0.1:8404
  mode http
  stats enable
  stats uri /stats
```

Validate and reload HAProxy:

```bash
sudo haproxy -c -f /etc/haproxy/haproxy.cfg && sudo systemctl reload haproxy
```

:::tip[Admin Console Over HTTPS Health Checks]
If you enabled TLS on port `18081` (`jmqx.admin.panel.tls.enabled: true`), append `check-ssl verify none` (or `verify required ca-file /etc/jmqx/certs/ca.pem`) to each `server` line in HAProxy so the `/readyz` health check speaks HTTPS.
:::

### 3.4 Production Nginx Configuration (Stream L4 + WebSocket `/mqtt`)

Use Nginx `stream {}` for raw MQTT/MQTTS TCP balancing and `http {}` for WebSocket/WSS (`/mqtt`) with proper `Upgrade` and `Connection` headers:

```nginx title="/etc/nginx/nginx.conf (relevant sections)"
worker_processes auto;
worker_rlimit_nofile 2097152;

events {
  worker_connections 65536;
  multi_accept on;
}

# L4 TCP balancing for MQTT (1883) and MQTTS (8883)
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

  # TLS passthrough to JMQX MQTTS listener
  server {
    listen 8883;
    proxy_connect_timeout 5s;
    proxy_timeout 3600s;
    proxy_pass jmqx_mqtts_tcp;
  }

  # Alternative: TLS termination at Nginx (uncomment instead of passthrough above)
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

# L7 HTTP/HTTPS reverse proxy for MQTT over WebSocket (/mqtt)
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

Validate and reload Nginx:

```bash
sudo nginx -t && sudo systemctl reload nginx
```

## 4. Key Parameters & Metrics

| Parameter | Default | Notes |
| --- | --- | --- |
| `jmqx.broker.mqtts.enabled` / `port` | `false` / `8883` | Enables MQTT over TLS listener |
| `jmqx.broker.wss.enabled` / `port` / `path` | `false` / `8084` / `/mqtt` | Enables MQTT over WebSocket TLS listener |
| `jmqx.broker.tls.certChainFile` | `""` | PEM certificate chain shared by MQTTS and WSS |
| `jmqx.broker.tls.privateKeyFile` | `""` | PKCS#8 private key shared by MQTTS and WSS |
| `jmqx.broker.tls.privateKeyPassword` | `""` | Optional password for encrypted broker PKCS#8 keys |
| `jmqx.admin.panel.tls.enabled` | `false` | Enables HTTPS on Admin Console / API v2 (`18081`) |
| `jmqx.admin.panel.tls.certChainFile` | `""` | PEM certificate chain for port `18081` |
| `jmqx.admin.panel.tls.privateKeyFile` | `""` | **Unencrypted** PKCS#8 private key for port `18081` |
| `jmqx.broker.readerIdleSeconds` | `120` | Keep LB `timeout tunnel` / `proxy_timeout` larger than client keep-alive × 1.5 |

Monitor active connections, TLS ingress saturation, and drain state via `/metrics` on port `18081` and your load balancer's stats endpoint (see [Observability & Tracing](./observability-and-tracing.md)).

## 5. Constraints & Gotchas

- **Server-side TLS only (no mTLS CN authentication yet)**: JMQX supports server-side TLS encryption for MQTTS, WSS, and the Admin Console. Client-certificate mutual TLS (mTLS) verification and extracting client Common Name (`CN`) for MQTT authentication are **not yet implemented**—use username/password, JWT, or HTTP/webhook authentication inside the encrypted tunnel instead.
- **Open-source Nginx lacks active HTTP health checks in `stream {}`**: Unlike HAProxy (`option httpchk GET /readyz`), open-source Nginx relies on passive TCP failure detection (`max_fails`). For automated zero-downtime drains on port `18081/readyz`, prefer HAProxy, a cloud NLB with HTTP target health checks, or Kubernetes Services.
- **WebSocket path matching**: Both `websocket.path` and `wss.path` default to `/mqtt`. Ensure your reverse proxy does not strip or rewrite `/mqtt` unexpectedly.
- **Avoid short LB timeouts**: Default 60-second proxy timeouts drop idle MQTT clients before their keep-alive ping fires. Always set `timeout tunnel` (HAProxy) and `proxy_timeout` / `proxy_read_timeout` (Nginx) to `3600s` or higher.
- **Key permissions and rotation**: Changing certificate files on disk does not hot-reload the Netty `SslContext`. Plan a rolling restart using the graceful drain workflow in [Kubernetes & Helm](./kubernetes-and-helm.md) or [Multi-Node Cluster Deployment](./cluster-deployment.md).

## Related Guides

- [Multi-Node Cluster Deployment](./cluster-deployment.md)
- [Kubernetes & Helm Deployment](./kubernetes-and-helm.md)
- [Admin Console Operations](./admin-console.md)
- [Observability & Tracing](./observability-and-tracing.md)
- [Configuration Reference](../best-practices/configuration-reference.md)
