---
sidebar_position: 3
title: "Kubernetes & Helm Deployment"
description: "Deploy JMQX on Kubernetes using the official Helm OCI chart or raw manifests, configure dns:// headless service discovery, inspect every values.yaml field, and execute zero-downtime rolling upgrades with graceful DISCONNECT(0x8B) draining."
---

# Kubernetes & Helm Deployment

## 1. What Problem It Solves

Running a stateful distributed MQTT broker on Kubernetes introduces three operational challenges:

- **Stable consensus identity**: Core nodes need predictable DNS hostnames, persistent storage, and simultaneous bootstrap so Multi-Raft forms a quorum without manual IP editing.
- **Elastic edge scaling**: Replicant pods should scale automatically with CPU load without joining or destabilizing the Core consensus quorum.
- **Zero-downtime rolling upgrades**: Terminating a pod carrying tens of thousands of MQTT sessions abruptly triggers client reconnect storms and dropped traffic.

JMQX packages both an official **Helm OCI chart** (`oci://ghcr.io/lcwseven/charts/jmqx`) and standalone manifests under `deploy/k8s/` that combine a `Core` `StatefulSet`, a `Replicant` `Deployment` with optional HPA, `dns://` headless service discovery, readiness probes, and paced `DISCONNECT(0x8B)` connection draining.

## 2. Internal Mechanism

### 2.1 `dns://` Headless Service Discovery

Both `Core` and `Replicant` pods are configured with:

```text
-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800
```

The Headless Service sets `clusterIP: None` and `publishNotReadyAddresses: true`. Every pod resolves `A` records directly from CoreDNS to discover all Core peers during bootstrap—even before readiness probes pass—while `Core` nodes derive their own `raft.serverId` and `raft.initialConf` deterministically from `${POD_NAME}.<headless-service>.${POD_NAMESPACE}.svc.cluster.local:17800`.

### 2.2 Zero-Downtime Rolling Upgrade & Graceful Drain (`0x8B`)

When Kubernetes terminates a pod during an upgrade or scale-down, the `lifecycle.preStop` hook orchestrates a rate-limited migration before `SIGTERM` arrives:

```mermaid
sequenceDiagram
  autonumber
  participant K8s as "Kubelet / EndpointSlice"
  participant Pod as "JMQX Pod (preStop)"
  participant Drain as "GracefulDrainController (:18081)"
  participant LB as "Service / Load Balancer"
  participant Client as "MQTT 5.0 Client"
  participant Peer as "Healthy Replicant Pod"

  K8s->>Pod: Begin termination (terminationGracePeriodSeconds: 90)
  Pod->>Drain: POST /api/v2/node/drain {"ratePerSecond":500}
  Drain-->>Drain: Set draining=true (broker + membership heartbeats)
  LB->>Drain: GET /readyz
  Drain-->>LB: HTTP 503 {"status":"DRAINING","remainingSessions":N}
  LB->>K8s: Remove pod from active traffic
  loop Paced at 1s / effectiveRate (default 500 conn/s)
    Drain->>Client: DISCONNECT (reason 0x8B Server Shutting Down)
    Client->>Peer: Reconnect evenly via LB
  end
  Note over Pod: preStop sleeps 15s while draining proceeds
  K8s->>Pod: SIGTERM after preStop finishes
  Pod->>K8s: Clean exit within 90s grace window
```

`GracefulDrainController` clamps `ratePerSecond` between `10` and `50000` (defaulting to `500` conn/s), runs on a virtual thread (`jmqx-graceful-drain`), rejects new `CONNECT` requests while draining, broadcasts `draining=true` through cluster heartbeats, and sends MQTT 5.0 `DISCONNECT(0x8B)` frames (MQTT 3.1.1 sockets are closed directly at the same paced rate).

## 3. Helm & Raw Manifest Deployment

### 3.1 Official Helm OCI Chart (Recommended)

The chart in `deploy/helm/jmqx/` is published to GHCR on every release (`version: 1.2.0`, `appVersion: "1.2.0"`):

```bash title="Install from GHCR OCI with production overrides"
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx --create-namespace \
  --set admin.password="replace-with-strong-password" \
  --set pdb.enabled=true \
  --set serviceMonitor.enabled=true \
  --set replicant.autoscaling.enabled=true
```

Or keep your configuration version-controlled in `my-values.yaml`:

```yaml title="my-values.yaml"
image:
  repository: ghcr.io/lcwseven/jmqx
  tag: "1.2.0"

jvm:
  heap: 4g

admin:
  username: admin
  existingSecret: jmqx-admin-credentials
  secretKey: password

core:
  replicas: 3
  routeShards: 4
  sessionShards: 4
  durability: balanced
  terminationGracePeriodSeconds: 90
  preStopDrainRate: 500
  resources:
    requests:
      cpu: "2"
      memory: 5Gi
    limits:
      cpu: "4"
      memory: 6Gi
  persistence:
    enabled: true
    storageClass: gp3
    size: 50Gi

replicant:
  enabled: true
  replicas: 3
  durability: memory_first
  autoscaling:
    enabled: true
    minReplicas: 3
    maxReplicas: 20
    targetCPUUtilizationPercentage: 70

mqttService:
  type: LoadBalancer
  annotations:
    service.beta.kubernetes.io/aws-load-balancer-type: nlb

pdb:
  enabled: true
  coreMinAvailable: 2
  replicantMinAvailable: 1

serviceMonitor:
  enabled: true
  interval: 15s
  scrapeTimeout: 10s
```

```bash title="Upgrade, inspect, access console, and roll back"
# Upgrade release with custom values
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx -f my-values.yaml

# Access the internal ClusterIP Admin Console safely
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# Check release history and roll back if needed
helm history jmqx -n jmqx
helm rollback jmqx 1 -n jmqx
```

### 3.2 Raw Manifest Deployment (`deploy/k8s/`)

If your pipeline prefers plain Kubernetes YAML without Helm:

```bash
# 1. Create admin credentials Secret (required for authenticated preStop drain)
kubectl create secret generic jmqx-admin-credentials \
  --from-literal=password="replace-with-strong-password"

# 2. Deploy 3-replica Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 3. Deploy Replicant Deployment + HPA (2-20 replicas, CPU 70%) + LoadBalancer Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 4. Deploy Prometheus Operator ServiceMonitor (optional)
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 5. Verify pods and readiness probe
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz
```

### 3.3 Manual Graceful Drain Commands

Before node maintenance or debugging a specific pod, trigger and monitor draining directly:

```bash title="Trigger and poll /api/v2/node/drain"
export ADMIN_PASSWORD="replace-with-strong-password"

# Inside the pod (or via kubectl port-forward)
curl -u "admin:$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/node/drain \
  -H 'Content-Type: application/json' \
  -d '{"ratePerSecond":500}'

# Poll drain progress
curl -s -u "admin:$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"startedAtMs":1767361200000,"completedAtMs":0}

# Confirm readiness probe returns HTTP 503 DRAINING
curl -i -s http://127.0.0.1:18081/readyz
```

## 4. Complete `values.yaml` Reference

Every parameter below is verified verbatim against `deploy/helm/jmqx/values.yaml`:

| Parameter | Default | Description |
| --- | --- | --- |
| `image.repository` | `ghcr.io/lcwseven/jmqx` | Container image repository |
| `image.tag` | `""` | Image tag override (defaults to chart `appVersion`) |
| `image.pullPolicy` | `IfNotPresent` | Image pull policy |
| `imagePullSecrets` | `[]` | List of image pull secret objects |
| `nameOverride` | `""` | Override chart name helper |
| `fullnameOverride` | `""` | Override full release resource name helper |
| `podSecurityContext.runAsNonRoot` | `true` | Enforce non-root execution (UID `1000` `jmqx` user) |
| `podSecurityContext.fsGroup` | `1000` | Group ownership applied to mounted volumes |
| `podSecurityContext.seccompProfile.type` | `RuntimeDefault` | Default seccomp syscall profile |
| `jvm.heap` | `2g` | Sets both `-Xms` and `-Xmx` (ZGC + Compact Object Headers enabled) |
| `jvm.extraOpts` | `""` | Additional JVM flags appended to both Core and Replicant |
| `admin.username` | `admin` | Admin Console login username |
| `admin.password` | `""` | Inline admin password (creates Secret if `existingSecret` is empty) |
| `admin.existingSecret` | `""` | Name of pre-created Secret holding admin password |
| `admin.secretKey` | `password` | Key name within the admin password Secret |
| `admin.service.type` | `ClusterIP` | Kubernetes Service type for Admin Console (`18081`) |
| `admin.service.port` | `18081` | Service port exposing `/admin`, API v2, probes, and `/metrics` |
| `core.replicas` | `3` | Core `StatefulSet` replica count (use odd numbers: `3` or `5`) |
| `core.routeShards` | `4` | Multi-Raft partition count for routing metadata |
| `core.sessionShards` | `4` | Multi-Raft partition count for session metadata |
| `core.durability` | `balanced` | Storage durability policy for Core nodes |
| `core.terminationGracePeriodSeconds` | `90` | Graceful shutdown timeout on Core pods |
| `core.preStopDrainRate` | `500` | `ratePerSecond` sent to `/api/v2/node/drain` in Core `preStop` |
| `core.resources.requests` | `cpu: "2"`, `memory: 3Gi` | Core CPU and memory requests |
| `core.resources.limits` | `cpu: "4"`, `memory: 4Gi` | Core CPU and memory limits |
| `core.persistence.enabled` | `true` | Provision PVCs via `volumeClaimTemplates` (uses `emptyDir` if `false`) |
| `core.persistence.storageClass` | `""` | StorageClass name (defaults to cluster default) |
| `core.persistence.accessModes` | `[ReadWriteOnce]` | PVC access modes |
| `core.persistence.size` | `50Gi` | Requested PVC size per Core pod |
| `core.extraJavaOpts` | `[]` | Extra JVM flags appended only to Core pods |
| `core.nodeSelector` | `{}` | Node selector constraints for Core pods |
| `core.tolerations` | `[]` | Tolerations for Core pods |
| `core.affinity` | `{}` | Affinity / anti-affinity rules for Core pods |
| `replicant.enabled` | `true` | Deploy the separate Replicant edge tier |
| `replicant.replicas` | `2` | Initial Replicant `Deployment` replica count |
| `replicant.durability` | `memory_first` | Storage durability policy for Replicant nodes |
| `replicant.terminationGracePeriodSeconds` | `90` | Graceful shutdown timeout on Replicant pods |
| `replicant.preStopDrainRate` | `500` | `ratePerSecond` sent to `/api/v2/node/drain` in Replicant `preStop` |
| `replicant.resources.requests` | `cpu: "2"`, `memory: 3Gi` | Replicant CPU and memory requests |
| `replicant.resources.limits` | `cpu: "4"`, `memory: 4Gi` | Replicant CPU and memory limits |
| `replicant.autoscaling.enabled` | `false` | Create `HorizontalPodAutoscaler` for Replicant tier |
| `replicant.autoscaling.minReplicas` | `2` | HPA minimum replica count |
| `replicant.autoscaling.maxReplicas` | `20` | HPA maximum replica count |
| `replicant.autoscaling.targetCPUUtilizationPercentage` | `70` | HPA target average CPU utilization |
| `replicant.extraJavaOpts` | `[]` | Extra JVM flags appended only to Replicant pods |
| `replicant.nodeSelector` | `{}` | Node selector constraints for Replicant pods |
| `replicant.tolerations` | `[]` | Tolerations for Replicant pods |
| `replicant.affinity` | `{}` | Affinity / anti-affinity rules for Replicant pods |
| `mqttService.type` | `LoadBalancer` | Service type exposing client MQTT/MQTTS/WS/WSS ports |
| `mqttService.annotations` | `{}` | Cloud load balancer annotations |
| `mqttService.ports.mqtt` | `1883` | MQTT TCP Service port |
| `mqttService.ports.mqtts` | `8883` | MQTTS TLS Service port |
| `mqttService.ports.ws` | `8083` | MQTT over WebSocket Service port |
| `mqttService.ports.wss` | `8084` | MQTT over WSS Service port |
| `pdb.enabled` | `false` | Enable `PodDisruptionBudget` manifests |
| `pdb.coreMinAvailable` | `2` | Minimum available Core pods during voluntary disruptions |
| `pdb.replicantMinAvailable` | `1` | Minimum available Replicant pods during voluntary disruptions |
| `serviceMonitor.enabled` | `false` | Create Prometheus Operator `ServiceMonitor` |
| `serviceMonitor.interval` | `15s` | Scrape interval for `/metrics` on port `admin` (`18081`) |
| `serviceMonitor.scrapeTimeout` | `10s` | Scrape timeout for `/metrics` |
| `serviceMonitor.labels` | `{}` | Additional labels required by your Prometheus selector |

## 5. Constraints & Gotchas

- **Unconfigured `admin.password` breaks `preStop` drain authentication**: If neither `admin.password` nor `admin.existingSecret` is set in the Helm chart, each pod generates a random password on first boot and logs it once—and the `preStop` hook skips the authenticated drain call because `JMQX_ADMIN_PASS` is empty. Always configure `admin.existingSecret` or `admin.password` in production.
- **Size `terminationGracePeriodSeconds` for your connection count**: At `500 conn/s`, draining 40,000 connections takes 80 seconds. If a single pod regularly holds more than ~35,000–40,000 connections, raise `preStopDrainRate` (up to `50000`) or increase `terminationGracePeriodSeconds` accordingly.
- **Memory limit vs. JVM heap headroom**: The default `jvm.heap: 2g` sits inside `limits.memory: 4Gi`, leaving room for Netty direct buffers, RocksDB block caches, and JVM metaspace. Keep container memory limits at least `1.5×–2×` `-Xmx`.
- **Keep `admin.service.type: ClusterIP`**: Port `18081` is never exposed on `mqttService`. Access it via `kubectl port-forward`, an internal authenticated Ingress, or enable HTTPS per [TLS & Load Balancing](./tls-and-load-balancing.md).
- **Do not scale `core.replicas` casually**: Changing `core.replicas` alters the Multi-Raft `initialConf` string rendered in the StatefulSet command; plan quorum membership changes intentionally and maintain an odd replica count (`3` or `5`) with `pdb.coreMinAvailable: 2`.
- **Note on `Core` TLS ports in the default chart**: The default `core-statefulset.yaml` exposes ports `1883`, `8083`, `7800`, `7900`, `17800`, and `18081`, while `replicant-deployment.yaml` additionally exposes `8883` and `8084` (which are targeted by `mqttService`). Mount TLS secrets and enable `mqtts`/`wss` when terminating TLS on Replicant pods directly.

## Related Guides

- [Multi-Node Cluster Deployment](./cluster-deployment.md)
- [TLS & Load Balancing](./tls-and-load-balancing.md)
- [Observability & Tracing](./observability-and-tracing.md)
- [Failure Drills](./failure-drills.md)
- [Core & Replicant Cluster Topology](../domain-model/cluster-topology.md)
