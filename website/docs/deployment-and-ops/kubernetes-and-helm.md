---
sidebar_position: 2
title: "Production Kubernetes Deployment & Zero-Downtime Upgrades"
description: "The deploy/k8s/ directory provides ready-to-use manifests for the Core StatefulSet, Replicant Deployment + HPA, and headless service discovery, with built-in /healthz, /readyz, and preStop graceful connection draining."
---

The deploy/k8s/ directory provides ready-to-use manifests for the Core StatefulSet, Replicant Deployment + HPA, and headless service discovery, with built-in /healthz, /readyz, and preStop graceful connection draining.

## Helm Chart Install (Recommended) {#k8s-helm}

The official chart in [deploy/helm/jmqx ↗](https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx) is published as an OCI artifact to GHCR on every release. It deploys the Core StatefulSet, Replicant Deployment, Headless/MQTT/Admin Services, non-root security context (`fsGroup: 1000`, `RuntimeDefault` seccomp), and optional Secret, HPA, PDB, and Prometheus `ServiceMonitor`.

```bash
# Install from GHCR OCI
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx --create-namespace \
  --set pdb.enabled=true \
  --set serviceMonitor.enabled=true \
  --set replicant.autoscaling.enabled=true

# Access the admin console safely (ClusterIP by default)
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# Upgrade or roll back
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx -f my-values.yaml
helm rollback jmqx 1 -n jmqx
```

### Key `values.yaml` Parameters

| Parameter | Default | Description |
| --- | --- | --- |
| `image.repository` / `tag` | `ghcr.io/lcwseven/jmqx` / chart version | Container image repository and tag override |
| `jvm.heap` / `extraOpts` | `2g` / empty | JVM heap size (ZGC + Compact Object Headers enabled by default) |
| `admin.username` / `password` / `existingSecret` | `admin` / empty / empty | Console credentials (generates random password on first start if unset) |
| `core.replicas` / `routeShards` / `sessionShards` | `3` / `4` / `4` | Core StatefulSet replicas and Multi-Raft partition counts |
| `core.durability` / `persistence.size` | `balanced` / `50Gi` | Core local storage durability policy and PVC size |
| `replicant.enabled` / `replicas` / `durability` | `true` / `2` / `memory_first` | Stateless access layer replicas and durability mode |
| `replicant.autoscaling.*` | `enabled: false` (`2–20`, CPU `70%`) | HorizontalPodAutoscaler configuration for Replicant nodes |
| `mqttService.type` | `LoadBalancer` | Service type exposing MQTT/MQTTS/WS/WSS ports (`1883/8883/8083/8084`) |
| `pdb.enabled` | `false` | Enable PodDisruptionBudget (`coreMinAvailable: 2`, `replicantMinAvailable: 1`) |
| `serviceMonitor.enabled` | `false` | Create Prometheus Operator `ServiceMonitor` (interval `15s`) |

## One-Command Deployment Manifests {#k8s-apply}

```bash
# 1. Deploy 3-replica Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 2. Deploy autoscaling Replicant Deployment + HPA (2-20 replicas, CPU 70%) + LB Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 3. Deploy Prometheus ServiceMonitor
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 4. Check rollout status and cluster membership
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz
```

## `dns://` Dynamic Cluster Discovery {#k8s-dns}

Both Replicant and Core nodes discover all Core peers automatically by resolving Headless Service A records via `-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800`. Meanwhile, cluster membership heartbeats renew leases every 5 seconds (15-second TTL) and dynamically refresh the inter-node forwarding directory, eliminating manual maintenance of static `nodeEndpoints`.

## Zero-Downtime Rolling Upgrades & Graceful Drain Sequence {#k8s-drain}

1. **Trigger Drain**: Before a Pod receives the termination signal, Kubernetes executes `lifecycle.preStop`, calling `POST http://127.0.0.1:18081/api/v2/node/drain` (default `500 conn/s`).
2. **Remove from Traffic**: Once the draining flag is set, `GET /readyz` immediately returns `HTTP 503 {"status":"DRAINING","remainingSessions":...}`, new `CONNECT` requests receive Server Unavailable, and load balancers stop routing new traffic to the Pod.
3. **Smooth Migration**: The node sends rate-limited `DISCONNECT(0x8B)` frames to existing MQTT 5.0 connections, guiding clients to reconnect evenly across healthy nodes without triggering reconnect storms.
4. **Cluster Notification**: Heartbeats broadcast `draining=true` cluster-wide. The process exits cleanly once connections reach zero or before `terminationGracePeriodSeconds: 90` expires.

```bash title="Manual Drain Trigger & Progress Check"
# ADMIN_PASSWORD is the admin password: generated on first start and printed in the log, or set via -Djmqx.admin.auth.password
curl -u admin:$ADMIN_PASSWORD -X POST http://127.0.0.1:18081/api/v2/node/drain \
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"ratePerSecond":500,...}
```
