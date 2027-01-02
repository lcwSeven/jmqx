---
sidebar_position: 2
title: "Kubernetes 生产部署与零中断升级"
description: "仓库 deploy/k8s/ 目录提供了开箱即用的 Core StatefulSet、Replicant Deployment + HPA 与无头服务发现清单，内置 /healthz、/readyz 与 preStop 优雅排水闭环。"
---

仓库 deploy/k8s/ 目录提供了开箱即用的 Core StatefulSet、Replicant Deployment + HPA 与无头服务发现清单，内置 /healthz、/readyz 与 preStop 优雅排水闭环。

## Helm Chart 安装（推荐） {#k8s-helm}

官方 Chart 位于 [deploy/helm/jmqx ↗](https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx)，每次发版自动推送 OCI 制品至 GHCR。默认部署 Core StatefulSet、Replicant Deployment、Headless/MQTT/Admin Service、非特权安全基线（`fsGroup: 1000`、`RuntimeDefault` seccomp），并可选开启 Secret、HPA、PDB 与 Prometheus `ServiceMonitor`。

```bash
# 从 GHCR OCI 直接安装
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \
  -n jmqx --create-namespace \
  --set pdb.enabled=true \
  --set serviceMonitor.enabled=true \
  --set replicant.autoscaling.enabled=true

# 安全访问管理控制台（默认 ClusterIP 不暴露公网）
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# 升级与回滚
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx -f my-values.yaml
helm rollback jmqx 1 -n jmqx
```

### 常用 `values.yaml` 参数参考

| 参数 | 默认值 | 说明 |
| --- | --- | --- |
| `image.repository` / `tag` | `ghcr.io/lcwseven/jmqx` / Chart 版本 | 容器镜像仓库与版本覆盖 |
| `jvm.heap` / `extraOpts` | `2g` / 空 | JVM 堆内存（默认启用 ZGC 与紧凑对象头） |
| `admin.username` / `password` / `existingSecret` | `admin` / 空 / 空 | 控制台凭据（未设置时首次启动自动生成随机密码） |
| `core.replicas` / `routeShards` / `sessionShards` | `3` / `4` / `4` | Core 副本数与 Multi-Raft 状态分片数 |
| `core.durability` / `persistence.size` | `balanced` / `50Gi` | Core 本地持久化策略与 PVC 容量 |
| `replicant.enabled` / `replicas` / `durability` | `true` / `2` / `memory_first` | 接入层副本数与落盘策略 |
| `replicant.autoscaling.*` | `enabled: false`（`2~20`，CPU `70%`） | Replicant HPA 自动扩缩容配置 |
| `mqttService.type` | `LoadBalancer` | 暴露 MQTT/MQTTS/WS/WSS（`1883/8883/8083/8084`）的 Service 类型 |
| `pdb.enabled` | `false` | 启用 PodDisruptionBudget（`coreMinAvailable: 2`，`replicantMinAvailable: 1`） |
| `serviceMonitor.enabled` | `false` | 创建 Prometheus Operator `ServiceMonitor`（采集周期 `15s`） |

## 一键部署清单 {#k8s-apply}

```bash
# 1. 部署 3 副本 Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 2. 部署可弹性扩容的 Replicant Deployment + HPA (2~20 副本, CPU 70%) + LB Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 3. 部署 Prometheus ServiceMonitor
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 4. 检查滚动状态与集群成员
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz
```

## `dns://` 动态集群发现 {#k8s-dns}

Replicant 与 Core 均通过 `-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800` 解析 Headless Service A 记录自动发现全部 Core 节点；同时，集群成员心跳每 5 秒续约一次租约（TTL 15 秒）并动态刷新节点间消息转发地址表，无需人工维护静态 `nodeEndpoints`。

## 零中断滚动发布与优雅排水时序 {#k8s-drain}

1. **触发排水**：Pod 收到终止信号前，Kubernetes 执行 `lifecycle.preStop` 调用 `POST http://127.0.0.1:18081/api/v2/node/drain`（默认 `500 conn/s`）。
2. **摘除流量**：排水标记置位后，`GET /readyz` 立即返回 `HTTP 503 {"status":"DRAINING","remainingSessions":...}`，新 `CONNECT` 返回 Server Unavailable，负载均衡器随即停止导入新流量。
3. **平滑迁移**：节点按设定速率分批向存量 MQTT 5.0 连接下发 `DISCONNECT(0x8B)`，引导客户端平滑重连至健康节点，避免瞬时重连风暴。
4. **集群通知**：心跳将 `draining=true` 同步给全集群；待连接归零或 `terminationGracePeriodSeconds: 90` 结束前进程安全退出。

```bash title="手动触发与进度查询"
# ADMIN_PASSWORD 为管理员口令：首次启动随机生成并打印在日志中，或用 -Djmqx.admin.auth.password 指定
curl -u admin:$ADMIN_PASSWORD -X POST http://127.0.0.1:18081/api/v2/node/drain \
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:$ADMIN_PASSWORD http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"ratePerSecond":500,...}
```
