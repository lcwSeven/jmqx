---
sidebar_position: 2
title: "Installation & Quick Start"
description: "This section covers JMQX system requirements, default ports, four startup options (Docker, Docker Compose, Fat JAR, and dev mode), and a post-startup checklist for health probes and the admin console."
---

This section covers JMQX system requirements, default ports, four startup options (Docker, Docker Compose, Fat JAR, and dev mode), and a post-startup checklist for health probes and the admin console.

## System Requirements & Default Ports {#qs-requirements}

| Item | Requirement / Recommended | Notes |
| --- | --- | --- |
| Java runtime | **Java 25+ LTS** | Not required on the host when running with Docker |
| Container runtime | Docker 24+ / Compose v2 | Recommended for quick evaluation and containerized deployments |
| Build tool | Maven 3.9+ | Required only when building from source |
| Operating system | Linux / macOS / Windows | Linux (x86_64 or arm64) is recommended for production |
| Memory & disk | 2 GB+ RAM / local SSD | For concurrent connections, persistent sessions, and offline messages |

| Port | Protocol / Purpose | Default State | Notes |
| --- | --- | --- | --- |
| `1883` | MQTT over TCP | Enabled | Supports MQTT 3.1.1 and 5.0 |
| `8883` | MQTTS (TLS) | Disabled | Enable by configuring TLS certificate and private key |
| `8083` | WebSocket | Enabled | Default path is `/mqtt` |
| `8084` | WSS (TLS) | Disabled | Default path is `/mqtt`; shares TLS certificates with MQTTS |
| `18081` | Admin Console & HTTP API | Enabled | Web console, REST API v2, health probes, and Prometheus `/metrics` |

## Option 1: One-Command Docker Launch {#qs-docker}

Pull the pre-built multi-architecture image from GHCR (based on Eclipse Temurin 25, with low-pause ZGC and compact object headers configured by default):

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0

# Inspect the generated admin password (printed once on first start)
docker logs jmqx | grep -i password
```

The console binds the loopback address by default; the container image sets `-Djmqx.admin.panel.host=0.0.0.0` inside its default `JMQX_JAVA_OPTS`. Keep that flag whenever you override `JMQX_JAVA_OPTS`.

## Option 2: Docker Compose (Monitoring & Local Cluster) {#qs-compose}

The repository ships ready-to-run Compose files for standalone + Prometheus/Grafana monitoring and a 3 Core + 1 Replicant cluster (the image runs as uid 1000, so run `mkdir -p data && sudo chown -R 1000:1000 data` before bind-mounting a host directory):

```bash
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx

# Standalone broker
docker compose up -d --build

# Standalone + Prometheus (:9090) + pre-built Grafana dashboard (:3000)
docker compose --profile monitoring up -d --build

# Local 3 Core + 1 Replicant cluster
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

## Option 3: Build & Run the Fat JAR with JDK 25 {#qs-jar}

By default, persistent sessions, offline messages, retained messages, and rules are stored locally under `data/`—no external database is required:

```bash
# 1. Compile and run unit tests
./mvnw -B clean test

# 2. Package the executable Fat JAR (written to jmqx-app/target/jmqx-app.jar)
./mvnw -B -pl jmqx-app -am -DskipTests package

# 3. Start with recommended JVM flags
java \
  -Xms2g -Xmx2g \
  -XX:+UseZGC \
  -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.broker.host=0.0.0.0 \
  -Djmqx.storage.durability=balanced \
  -jar jmqx-app/target/jmqx-app.jar
```

## Option 4: Quick Start in Development Mode {#qs-dev}

The repository already sets the required JDK module flags in `.mvn/jvm.config`. For local debugging, run:

```bash
./mvnw -pl jmqx-app -am exec:java
```

## Startup Checklist & Health Probes {#qs-verify}

Once startup completes (typically under 1 second), confirm the following log lines and HTTP endpoints:

1. `JMQX started on ...:1883` — the MQTT listener is ready.
2. `[ADMIN-PANEL] started at http://127.0.0.1:18081/admin/` — the admin console, API v2, and monitoring endpoints are ready.
3. Verify runtime health with the unauthenticated probes and Prometheus metrics endpoint:

```bash
curl -i http://127.0.0.1:18081/healthz
# HTTP/1.1 200 OK -> {"status":"UP"}

curl -i http://127.0.0.1:18081/readyz
# HTTP/1.1 200 OK -> {"status":"READY"}

curl -s http://127.0.0.1:18081/metrics | grep -E '^(jmqx_|jvm_gc_pause_seconds_max)' | head -n 20
```

:::tip[Admin Console Entry Point]
Open `http://127.0.0.1:18081/admin/` in your browser to inspect the cluster overview, connected clients, blacklist, Auth/ACL, bridges, **SQL Rule Engine**, **Log Tracing**, and **Node Operations** pages. The admin account is `admin`; its password is **generated on first start** and printed once in the log at WARN level (add `-Djmqx.admin.auth.password=...` to the start command to choose your own; it only applies on first start). After login the browser keeps a session token, never the password. In production change the password in the console and consider enabling HTTPS via `jmqx.admin.panel.tls.enabled`.
:::
