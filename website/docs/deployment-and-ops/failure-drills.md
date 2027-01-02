---
sidebar_position: 4
title: "Cluster Failure Drills & Troubleshooting Handbook"
description: "Four actionable production failure drill SOPs alongside a troubleshooting checklist for common SRE and platform engineering issues."
---

Four actionable production failure drill SOPs alongside a troubleshooting checklist for common SRE and platform engineering issues.

## 4 Standard Failure Drill SOPs {#drill-sops}

### Drill 1: Force-Kill the Core Leader (Verify Automatic Failover)

1. Prepare a 3 Core + 2 Replicant cluster and record `GET /api/v2/cluster/members` on each node.
2. Force-stop the Core node currently acting as Leader and confirm in the logs that the remaining two elect a new Leader within `electionTimeoutMs` (default `1000ms`).
3. Continue issuing subscriptions and `POST /api/v2/rules` on a Replicant to verify writes still commit successfully.

### Drill 2: Single Core Offline Restart & Catch-Up

Restart the stopped Core node and verify that it catches up automatically from cluster state and snapshots, keeping existing rules, retained messages, and persistent sessions consistent.

### Drill 3: Brief Replicant Disconnect & Automatic Recovery

Block port `7800` between a Replicant and Core for 5 seconds (less than the default `nodeDownCleanupDelayMs=15000`). After restoring connectivity, verify that the Replicant reconnects automatically and catches up losslessly from its last synchronized position without rebuilding global routes.

### Drill 4: Graceful Drain Zero-Loss Migration

Keep 5k MQTT 5.0 connections active under load, invoke `POST /api/v2/node/drain`, and verify that `/readyz` switches to `503` while existing clients migrate smoothly to healthy nodes without a spike in connection errors.

## Troubleshooting FAQ {#drill-faq}

| Symptom | Cause & Resolution |
| --- | --- |
| Startup fails with `Unable to make field ... ArrayList.elementData accessible` | Missing JVM module-open flags. Add `--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED`. |
| Persistent storage throws `LOCK: No locks available` | Multiple JMQX processes opened the same local data directory. Assign a dedicated data directory or separate Kubernetes PVC to each node (see the storage path setting in your deployment manifest). |
| Shared subscription consumers receive no messages | Check in order: (1) format is `$share/{group}/{filter}`; (2) topic matches; (3) ACL allows both `SUBSCRIBE` and `PUBLISH`; (4) consumer connection is healthy and writable; (5) cluster state partitions have an elected Leader. |
| How to verify Linux enabled `io_uring` / `epoll` | Check the network transport detection line in the startup logs, or explicitly pass `-Djmqx.transport.type=io_uring` / `epoll`. |
| Rule update returns HTTP `400` | The rule SQL validator rejected a syntax error (for example, missing `FROM "topicFilter"` or an unquoted topic). Fix it per the response `message`; running rules remain unaffected. |
