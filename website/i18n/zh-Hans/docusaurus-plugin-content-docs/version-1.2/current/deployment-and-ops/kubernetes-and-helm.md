---
sidebar_position: 3
title: "Kubernetes 与 Helm 部署"
description: "通过官方 Helm OCI Chart 或原生 YAML 清单在 Kubernetes 部署 JMQX，配置 dns:// Headless Service 自动发现，查阅完整 values.yaml 参数表，并实现基于 DISCONNECT(0x8B) 优雅排水的零停机滚动升级。"
---

# Kubernetes 与 Helm 部署

## 1. 解决什么问题

在 Kubernetes 上运行有状态的分布式 MQTT Broker 通常面临三项运维挑战：

- **稳定的共识身份**：Core 节点需要可预测的 DNS 主机名、持久化存储与并行引导能力，使 Multi-Raft 无需手工配置 IP 即可选举出 Leader。
- **边缘层弹性扩缩容**：Replicant Pod 应当随 CPU 负载自动扩缩容，同时不加入或扰动 Core 共识多数派。
- **零停机滚动升级**：直接终止承载数万 MQTT 会话的 Pod 会导致业务中断并引发客户端重连风暴。

JMQX 同时提供官方 **Helm OCI Chart**（`oci://ghcr.io/lcwseven/charts/jmqx`）与 `deploy/k8s/` 原生清单，内置 `Core` `StatefulSet`、`Replicant` `Deployment`（含可选 HPA）、`dns://` Headless Service 自动发现、就绪探针以及限速 `DISCONNECT(0x8B)` 优雅排水机制。

## 2. 内部机制

### 2.1 `dns://` Headless Service 自动发现

`Core` 与 `Replicant` Pod 均配置了以下启动参数：

```text
-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800
```

Headless Service 设置了 `clusterIP: None` 与 `publishNotReadyAddresses: true`。所有 Pod 在引导期直接从 CoreDNS 解析 `A` 记录以发现全部 Core 节点（即使就绪探针尚未通过），而 `Core` 节点则通过 `${POD_NAME}.<headless-service>.${POD_NAMESPACE}.svc.cluster.local:17800` 自动生成自身的 `raft.serverId` 与 `raft.initialConf`。

### 2.2 零停机滚动升级与优雅排水（`0x8B`）时序

当 Kubernetes 在升级或缩容过程中终止 Pod 时，`lifecycle.preStop` 钩子会在 `SIGTERM` 到达前触发限速连接迁移：

```mermaid
sequenceDiagram
  autonumber
  participant K8s as "Kubelet / EndpointSlice"
  participant Pod as "JMQX Pod (preStop)"
  participant Drain as "GracefulDrainController (:18081)"
  participant LB as "Service / 负载均衡器"
  participant Client as "MQTT 5.0 客户端"
  participant Peer as "健康 Replicant Pod"

  K8s->>Pod: 启动终止流程 (terminationGracePeriodSeconds: 90)
  Pod->>Drain: POST /api/v2/node/drain {"ratePerSecond":500}
  Drain-->>Drain: 置位 draining=true (Broker + 成员心跳)
  LB->>Drain: GET /readyz
  Drain-->>LB: HTTP 503 {"status":"DRAINING","remainingSessions":N}
  LB->>K8s: 从活跃流量池摘除该 Pod
  loop 按 1s / effectiveRate 限速断开 (默认 500 conn/s)
    Drain->>Client: DISCONNECT (原因码 0x8B Server Shutting Down)
    Client->>Peer: 经由 LB 均匀重连至其他节点
  end
  Note over Pod: preStop 休眠 15s，排水在虚拟线程持续推进
  K8s->>Pod: preStop 结束后发送 SIGTERM
  Pod->>K8s: 在 90s 宽限期内平稳退出
```

`GracefulDrainController` 会将 `ratePerSecond` 限制在 `[10, 50000]`（默认 `500` conn/s），在虚拟线程 `jmqx-graceful-drain` 上拒绝新的 `CONNECT` 请求、通过集群心跳广播 `draining=true`，并向 MQTT 5.0 客户端发送 `DISCONNECT(0x8B)` 报文（MQTT 3.1.1 连接则按相同速率直接关闭）。

## 3. Helm 与原生清单部署

### 3.1 官方 Helm OCI Chart（推荐）

`deploy/helm/jmqx/` 下的 Chart 会随每次发版推送至 GHCR OCI 仓库（`version: 1.2.0`，`appVersion: "1.2.0"`）：

```bash title="通过 GHCR OCI 一键安装并开启生产护栏"
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx --create-namespace \
  --set admin.password="replace-with-strong-password" \
  --set pdb.enabled=true \
  --set serviceMonitor.enabled=true \
  --set replicant.autoscaling.enabled=true
```

生产环境建议将定制参数写入 `my-values.yaml` 并纳入版本控制：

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

```bash title="升级、访问控制台与回滚"
# 使用自定义配置升级
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx -f my-values.yaml

# 安全访问内部 ClusterIP 管理控制台
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# 查看发布历史并按需回滚
helm history jmqx -n jmqx
helm rollback jmqx 1 -n jmqx
```

### 3.2 原生 YAML 清单部署（`deploy/k8s/`）

如果发布流水线不使用 Helm，可直接应用仓库中的原生清单：

```bash
# 1. 创建管理员凭据 Secret（确保 preStop 排水钩子能够通过鉴权）
kubectl create secret generic jmqx-admin-credentials \
  --from-literal=password="replace-with-strong-password"

# 2. 部署 3 副本 Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 3. 部署 Replicant Deployment + HPA（2-20 副本，CPU 70%）+ LoadBalancer Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 4. 部署 Prometheus Operator ServiceMonitor（可选）
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 5. 检查 Pod 与就绪探针状态
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz
```

### 3.3 手动触发优雅排水命令

节点维护或排查单台 Pod 时，可直接通过 API 手动触发并观察排水进度：

```bash title="触发并轮询 /api/v2/node/drain"
export ADMIN_PASSWORD="replace-with-strong-password"

# 在 Pod 内执行（或通过 kubectl port-forward 访问）
curl -u "admin:$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/node/drain \
  -H 'Content-Type: application/json' \
  -d '{"ratePerSecond":500}'

# 轮询排水进度
curl -s -u "admin:$ADMIN_PASSWORD" http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"startedAtMs":1767361200000,"completedAtMs":0}

# 确认就绪探针返回 HTTP 503 DRAINING
curl -i -s http://127.0.0.1:18081/readyz
```

## 4. 完整 `values.yaml` 参数参考

以下参数与仓库文件 `deploy/helm/jmqx/values.yaml` 逐项核对一致：

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `image.repository` | `ghcr.io/lcwseven/jmqx` | 容器镜像仓库地址 |
| `image.tag` | `""` | 镜像标签覆盖（留空时默认使用 Chart `appVersion`） |
| `image.pullPolicy` | `IfNotPresent` | 镜像拉取策略 |
| `imagePullSecrets` | `[]` | 私有镜像仓库拉取密钥列表 |
| `nameOverride` | `""` | 覆盖 Chart 名称模板 |
| `fullnameOverride` | `""` | 覆盖完整资源名称模板 |
| `podSecurityContext.runAsNonRoot` | `true` | 强制非 root 运行（UID `1000` `jmqx` 用户） |
| `podSecurityContext.fsGroup` | `1000` | 挂载数据卷的文件组属主 |
| `podSecurityContext.seccompProfile.type` | `RuntimeDefault` | 默认 seccomp 系统调用配置 |
| `jvm.heap` | `2g` | 同时设置 `-Xms` 与 `-Xmx`（默认开启 ZGC 与紧凑对象头） |
| `jvm.extraOpts` | `""` | 追加到 Core 与 Replicant 的额外 JVM 参数 |
| `admin.username` | `admin` | 管理控制台登录用户名 |
| `admin.password` | `""` | 内联管理员密码（未指定 `existingSecret` 时自动创建 Secret） |
| `admin.existingSecret` | `""` | 预先创建的管理员密码 Secret 名称 |
| `admin.secretKey` | `password` | Secret 中存放密码的键名 |
| `admin.service.type` | `ClusterIP` | 管理控制台 Service 类型（`18081`） |
| `admin.service.port` | `18081` | 暴露 `/admin`、API v2、探针与 `/metrics` 的端口 |
| `core.replicas` | `3` | Core `StatefulSet` 副本数（请保持奇数：`3` 或 `5`） |
| `core.routeShards` | `4` | 路由元数据 Multi-Raft 分片数 |
| `core.sessionShards` | `4` | 会话元数据 Multi-Raft 分片数 |
| `core.durability` | `balanced` | Core 节点本地存储持久性策略 |
| `core.terminationGracePeriodSeconds` | `90` | Core Pod 优雅终止宽限期（秒） |
| `core.preStopDrainRate` | `500` | Core `preStop` 传给 `/api/v2/node/drain` 的 `ratePerSecond` |
| `core.resources.requests` | `cpu: "2"`, `memory: 3Gi` | Core CPU 与内存请求 |
| `core.resources.limits` | `cpu: "4"`, `memory: 4Gi` | Core CPU 与内存上限 |
| `core.persistence.enabled` | `true` | 通过 `volumeClaimTemplates` 申请 PVC（`false` 时退化为 `emptyDir`） |
| `core.persistence.storageClass` | `""` | StorageClass 名称（留空使用集群默认） |
| `core.persistence.accessModes` | `[ReadWriteOnce]` | PVC 访问模式 |
| `core.persistence.size` | `50Gi` | 每个 Core Pod 的 PVC 容量 |
| `core.extraJavaOpts` | `[]` | 仅追加到 Core Pod 的额外 JVM 参数 |
| `core.nodeSelector` | `{}` | Core Pod 节点选择器 |
| `core.tolerations` | `[]` | Core Pod 容忍度 |
| `core.affinity` | `{}` | Core Pod 亲和性 / 反亲和性规则 |
| `replicant.enabled` | `true` | 是否部署独立的 Replicant 接入层 |
| `replicant.replicas` | `2` | Replicant `Deployment` 初始副本数 |
| `replicant.durability` | `memory_first` | Replicant 节点本地存储持久性策略 |
| `replicant.terminationGracePeriodSeconds` | `90` | Replicant Pod 优雅终止宽限期（秒） |
| `replicant.preStopDrainRate` | `500` | Replicant `preStop` 传给 `/api/v2/node/drain` 的 `ratePerSecond` |
| `replicant.resources.requests` | `cpu: "2"`, `memory: 3Gi` | Replicant CPU 与内存请求 |
| `replicant.resources.limits` | `cpu: "4"`, `memory: 4Gi` | Replicant CPU 与内存上限 |
| `replicant.autoscaling.enabled` | `false` | 是否为 Replicant 创建 `HorizontalPodAutoscaler` |
| `replicant.autoscaling.minReplicas` | `2` | HPA 最小副本数 |
| `replicant.autoscaling.maxReplicas` | `20` | HPA 最大副本数 |
| `replicant.autoscaling.targetCPUUtilizationPercentage` | `70` | HPA 目标平均 CPU 利用率 |
| `replicant.extraJavaOpts` | `[]` | 仅追加到 Replicant Pod 的额外 JVM 参数 |
| `replicant.nodeSelector` | `{}` | Replicant Pod 节点选择器 |
| `replicant.tolerations` | `[]` | Replicant Pod 容忍度 |
| `replicant.affinity` | `{}` | Replicant Pod 亲和性 / 反亲和性规则 |
| `mqttService.type` | `LoadBalancer` | 暴露 MQTT/MQTTS/WS/WSS 的 Service 类型 |
| `mqttService.annotations` | `{}` | 云厂商负载均衡器注解 |
| `mqttService.ports.mqtt` | `1883` | MQTT TCP Service 端口 |
| `mqttService.ports.mqtts` | `8883` | MQTTS TLS Service 端口 |
| `mqttService.ports.ws` | `8083` | MQTT over WebSocket Service 端口 |
| `mqttService.ports.wss` | `8084` | MQTT over WSS Service 端口 |
| `pdb.enabled` | `false` | 是否启用 `PodDisruptionBudget` |
| `pdb.coreMinAvailable` | `2` | 自愿中断期间 Core 最少可用 Pod 数 |
| `pdb.replicantMinAvailable` | `1` | 自愿中断期间 Replicant 最少可用 Pod 数 |
| `serviceMonitor.enabled` | `false` | 是否创建 Prometheus Operator `ServiceMonitor` |
| `serviceMonitor.interval` | `15s` | 抓取 `admin`（`18081`）`/metrics` 的周期 |
| `serviceMonitor.scrapeTimeout` | `10s` | `/metrics` 抓取超时时间 |
| `serviceMonitor.labels` | `{}` | 匹配 Prometheus 选择器所需的附加标签 |

## 5. 限制与常见陷阱

- **未配置 `admin.password` 会导致 `preStop` 排水失效**：在 Helm Chart 中，若既未设置 `admin.password` 也未设置 `admin.existingSecret`，每个 Pod 首次启动时会随机生成密码且 `JMQX_ADMIN_PASS` 为空，`preStop` 钩子将跳过排水 API 调用。生产环境请务必配置 `admin.existingSecret` 或 `admin.password`。
- **按单 Pod 连接规模调整 `terminationGracePeriodSeconds`**：在 `500 conn/s` 速率下，排空 40,000 条连接约需 80 秒。若单 Pod 长期承载超过 3.5 万～4 万条连接，请同步提高 `preStopDrainRate`（最高 `50000`）或调大 `terminationGracePeriodSeconds`。
- **容器内存上限与 JVM 堆留白**：默认 `jvm.heap: 2g` 搭配 `limits.memory: 4Gi`，为 Netty 堆外直接内存、RocksDB 块缓存及元空间留出缓冲。请保持容器内存上限至少为 `-Xmx` 的 `1.5×～2×`。
- **保持 `admin.service.type: ClusterIP`**：默认 `mqttService` 刻意不暴露 `18081`。请通过 `kubectl port-forward`、带鉴权的内网 Ingress 访问，或按 [TLS 与负载均衡](./tls-and-load-balancing.md) 启用 HTTPS。
- **谨慎调整 `core.replicas`**：修改 `core.replicas` 会改变 StatefulSet 渲染出的 Multi-Raft `initialConf`；变更共识成员需有计划地执行，并保持奇数副本（`3` 或 `5`）与 `pdb.coreMinAvailable: 2`。
- **默认 Chart 中 `Core` 与 `Replicant` 暴露端口差异**：默认 `core-statefulset.yaml` 暴露 `1883`、`8083`、`7800`、`7900`、`17800` 与 `18081`，而 `replicant-deployment.yaml` 额外暴露 `8883` 和 `8084`（由 `mqttService` 指向）。若直接在 Replicant Pod 上终止 TLS，请挂载证书 Secret 并开启 `mqtts`/`wss`。

## 相关文档

- [多节点集群部署](./cluster-deployment.md)
- [TLS 与负载均衡](./tls-and-load-balancing.md)
- [可观测性与追踪](./observability-and-tracing.md)
- [故障演练](./failure-drills.md)
- [Core 与 Replicant 集群拓扑模型](../domain-model/cluster-topology.md)
