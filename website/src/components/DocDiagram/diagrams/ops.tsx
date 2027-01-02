import React from 'react';
import {
  Arrow,
  CurvedArrow,
  DiagramFrame,
  GroupZone,
  NodeCard,
  Pill,
  SequenceDiagram,
  TONE_COLOR,
} from '../primitives';

function ClusterPortsTopology({isZh}: {isZh: boolean}) {
  return (
    <DiagramFrame
      height={522}
      title={isZh ? '集群端口拓扑与安全边界' : 'Cluster Ports & Security Boundaries'}
      subtitle={
        isZh
          ? '四区网络隔离覆盖全部 8 个端口，附配置覆盖优先级'
          : '8 ports across 4 network zones + config override precedence'
      }
      legend={[
        {label: isZh ? '客户端' : 'Client', tone: 'emerald'},
        {label: isZh ? '集群通信' : 'Internal', tone: 'sky'},
        {label: isZh ? 'Raft 仲裁' : 'Raft', tone: 'violet'},
        {label: isZh ? '运维管理' : 'Admin', tone: 'amber'},
      ]}
      caption={
        isZh
          ? '仅将客户端监听端口暴露给负载均衡；7800/7900 与 17800 保持内网隔离；18081 默认仅绑定回环地址 127.0.0.1。'
          : 'Expose only client ports behind a load balancer. Keep 7800/7900 and 17800 on private subnets; 18081 binds to 127.0.0.1 by default.'
      }>
      {/* Zone 1: Public / LB Zone */}
      <GroupZone
        x={28}
        y={86}
        w={232}
        h={292}
        label={isZh ? '公网 / 负载均衡区' : 'Public / LB Zone'}
        tone="emerald"
      />
      <Pill
        x={144}
        y={126}
        h={19}
        label={isZh ? '面向公网与设备端' : 'Internet / Devices'}
        tone="emerald"
        fontSize={9.2}
        centered
      />
      <NodeCard
        x={42}
        y={146}
        w={204}
        h={48}
        title="1883 · MQTT"
        lines={[isZh ? 'TCP 明文接入' : 'Plain TCP (MQTT 3.1.1 / 5.0)']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.6}
      />
      <NodeCard
        x={42}
        y={202}
        w={204}
        h={48}
        title="8883 · MQTTS"
        lines={[isZh ? 'TLS 加密接入' : 'TLS / mTLS over TCP']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.6}
      />
      <NodeCard
        x={42}
        y={258}
        w={204}
        h={48}
        title="8083 · WS"
        lines={[isZh ? 'WebSocket 明文接入' : 'Plain WebSocket (/mqtt)']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.6}
      />
      <NodeCard
        x={42}
        y={314}
        w={204}
        h={48}
        title="8084 · WSS"
        lines={[isZh ? '安全 WebSocket 接入' : 'Secure WebSocket (TLS)']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.6}
      />

      {/* Zone 2: Cluster Internal Only */}
      <GroupZone
        x={278}
        y={86}
        w={232}
        h={292}
        label={isZh ? '集群内部通信区' : 'Cluster Internal Only'}
        tone="sky"
      />
      <Pill
        x={394}
        y={126}
        h={19}
        label={isZh ? '仅限 VPC / 私有子网' : 'VPC / Private Subnet'}
        tone="sky"
        fontSize={9.2}
        centered
      />
      <NodeCard
        x={292}
        y={146}
        w={204}
        h={74}
        title="7800 · Core RPC"
        lines={
          isZh
            ? ['Core 控制面 RPC 同步', '节点元数据与状态协调']
            : ['Core RPC control plane', 'Metadata & state sync']
        }
        tone="sky"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <NodeCard
        x={292}
        y={232}
        w={204}
        h={74}
        title={isZh ? '7900 · 直连转发' : '7900 · Direct Forward'}
        lines={
          isZh
            ? ['跨节点高频消息中继', '低延迟 PUBLISH 转发']
            : ['Cross-node PUBLISH relay', 'Low-latency data path']
        }
        tone="sky"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <NodeCard
        x={292}
        y={316}
        w={204}
        h={46}
        title={isZh ? '严禁暴露到公网' : 'Block From Public'}
        lines={[isZh ? '防火墙仅放行集群网段' : 'Allow cluster CIDR only']}
        tone="sky"
        subtle
        accent="none"
        titleSize={10.8}
        lineSize={9.2}
      />

      {/* Zone 3: Core-Only Quorum */}
      <GroupZone
        x={528}
        y={86}
        w={232}
        h={292}
        label={isZh ? 'Core 仲裁专用区' : 'Core-Only Quorum'}
        tone="violet"
      />
      <Pill
        x={644}
        y={126}
        h={19}
        label={isZh ? '仅 Core 节点互通' : 'Core Nodes Only'}
        tone="violet"
        fontSize={9.2}
        centered
      />
      <NodeCard
        x={542}
        y={146}
        w={204}
        h={136}
        badge={isZh ? '一致性仲裁' : 'CONSENSUS'}
        title="17800 · Multi-Raft"
        lines={
          isZh
            ? ['Leader 选举与心跳', 'WAL 日志复制与快照', '会话与订阅元数据']
            : ['Leader election & heartbeat', 'WAL replication & snapshots', 'Session & sub metadata']
        }
        tone="violet"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />
      <NodeCard
        x={542}
        y={296}
        w={204}
        h={66}
        title={isZh ? '推荐奇数节点' : 'Odd Core Count'}
        lines={
          isZh
            ? ['建议 3 或 5 个 Core 节点', 'Replicant 不加入仲裁']
            : ['3 or 5 Core nodes recommended', 'Replicants do not join']
        }
        tone="violet"
        subtle
        accent="none"
        titleSize={11}
        lineSize={9.3}
      />

      {/* Zone 4: Private Admin & Metrics */}
      <GroupZone
        x={778}
        y={86}
        w={232}
        h={292}
        label={isZh ? '管理与监控私有区' : 'Private Admin & Metrics'}
        tone="amber"
      />
      <Pill
        x={894}
        y={126}
        h={19}
        label={isZh ? '默认 127.0.0.1' : 'Default 127.0.0.1'}
        tone="amber"
        fontSize={9.2}
        centered
      />
      <NodeCard
        x={792}
        y={146}
        w={204}
        h={136}
        badge={isZh ? '默认回环' : 'LOOPBACK'}
        title="18081 · Admin / API"
        lines={
          isZh
            ? ['控制台  /admin/', '管理接口  /api/v2/*', '监控指标  /metrics']
            : ['Console  /admin/', 'REST API  /api/v2/*', 'Metrics  /metrics']
        }
        tone="amber"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <NodeCard
        x={792}
        y={296}
        w={204}
        h={66}
        title={isZh ? '健康检查探针' : 'Health Probes'}
        lines={
          isZh
            ? ['/healthz  存活探针', '/readyz  就绪探针']
            : ['/healthz  (liveness)', '/readyz  (readiness)']
        }
        tone="amber"
        subtle
        accent="none"
        titleSize={11}
        lineSize={9.4}
        monoLine
      />

      {/* Bottom strip: Config Override Precedence */}
      <GroupZone
        x={28}
        y={398}
        w={984}
        h={100}
        label={
          isZh
            ? '配置覆盖优先级（从低到高）'
            : 'Config Override Precedence (Low → High)'
        }
        tone="neutral"
        dashed
      />
      <NodeCard
        x={54}
        y={430}
        w={206}
        h={54}
        title={isZh ? '模块默认配置' : 'Module Defaults'}
        lines={['config/*.yaml']}
        tone="neutral"
        subtle
        accent="none"
        titleSize={11.4}
        lineSize={9.8}
        monoLine
      />
      <Arrow x1={260} y1={457} x2={292} y2={457} tone="sky" />
      <NodeCard
        x={296}
        y={430}
        w={206}
        h={54}
        title={isZh ? '主配置覆盖' : 'jmqx.yaml Override'}
        lines={['jmqx.yaml']}
        tone="sky"
        accent="left"
        titleSize={11.4}
        lineSize={9.8}
        monoLine
      />
      <Arrow x1={502} y1={457} x2={534} y2={457} tone="amber" />
      <NodeCard
        x={538}
        y={430}
        w={206}
        h={54}
        title={isZh ? 'JVM -D 参数' : 'JVM -D Flags'}
        lines={['-Djmqx.key=value']}
        tone="amber"
        accent="left"
        titleSize={11.4}
        lineSize={9.8}
        monoLine
      />
      <Arrow x1={744} y1={457} x2={776} y2={457} tone="emerald" />
      <NodeCard
        x={780}
        y={430}
        w={206}
        h={54}
        title={isZh ? '最终生效配置' : 'Effective Config'}
        lines={[isZh ? '运行时实际生效值' : 'Active runtime state']}
        tone="emerald"
        accent="left"
        titleSize={11.4}
        lineSize={9.8}
      />
    </DiagramFrame>
  );
}

function TlsLbModes({isZh}: {isZh: boolean}) {
  return (
    <DiagramFrame
      height={478}
      title={isZh ? 'TLS 与负载均衡部署模式对比' : 'TLS & Load Balancer Deployment Modes'}
      subtitle={
        isZh
          ? '负载均衡终结 TLS 与四层透传端到端 mTLS 对比'
          : 'Termination at LB vs. L4 passthrough with end-to-end mTLS'
      }
      caption={
        isZh
          ? '内网完全可信且需集中轮换证书时可选方案 A；若需设备双向证书认证（mTLS）或零信任链路加密，请选择方案 B。'
          : 'Use Option A for centralized cert management in a trusted VPC; use Option B for zero-trust transit or client-certificate mTLS.'
      }>
      {/* Option A */}
      <GroupZone
        x={28}
        y={86}
        w={480}
        h={314}
        label={isZh ? '方案 A：负载均衡终结 TLS' : 'Option A: TLS Termination at LB'}
        badge={isZh ? '常用' : 'Common'}
        tone="sky"
      />
      <NodeCard
        x={108}
        y={124}
        w={320}
        h={56}
        title={isZh ? 'MQTT / WS 客户端' : 'MQTT / WS Clients'}
        lines={[isZh ? '校验负载均衡器提供的 TLS 证书' : 'Verify the TLS certificate served by LB']}
        tone="neutral"
        accent="top"
        titleSize={12}
        lineSize={9.8}
      />
      <Arrow
        x1={268}
        y1={180}
        x2={268}
        y2={224}
        tone="emerald"
        label={isZh ? 'TLS 加密  :8883 / :8084' : 'TLS  :8883 / :8084'}
      />
      <NodeCard
        x={108}
        y={226}
        w={320}
        h={58}
        title={isZh ? 'HAProxy / Nginx（终结 TLS）' : 'HAProxy / Nginx (TLS Termination)'}
        lines={[
          isZh
            ? '卸载握手开销，集中管理证书与续期'
            : 'Offloads TLS handshake & centralizes certs',
        ]}
        tone="sky"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <Arrow
        x1={268}
        y1={284}
        x2={268}
        y2={328}
        tone="amber"
        dashed
        label={isZh ? '内网明文 TCP  :1883 / :8083' : 'Plain TCP  :1883 / :8083'}
      />
      <NodeCard
        x={108}
        y={330}
        w={320}
        h={54}
        title={isZh ? 'JMQX Broker 节点' : 'JMQX Broker Node'}
        lines={[isZh ? '监听内网明文端口（仅 VPC 内网）' : 'Plain listener inside private VPC only']}
        tone="emerald"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />

      {/* Option B */}
      <GroupZone
        x={532}
        y={86}
        w={480}
        h={314}
        label={isZh ? '方案 B：TLS 透传 / 端到端 mTLS' : 'Option B: TLS Passthrough / mTLS'}
        badge={isZh ? '高安全' : 'mTLS'}
        tone="emerald"
      />
      <NodeCard
        x={612}
        y={124}
        w={320}
        h={56}
        title={isZh ? 'IoT 设备客户端' : 'IoT Device Clients'}
        lines={[isZh ? '携带客户端证书（X.509）完成双向认证' : 'Present X.509 client cert for mTLS']}
        tone="neutral"
        accent="top"
        titleSize={12}
        lineSize={9.8}
      />
      <Arrow
        x1={772}
        y1={180}
        x2={772}
        y2={224}
        tone="emerald"
        label={isZh ? '端到端 TLS  :8883 / :8084' : 'End-to-End TLS  :8883 / :8084'}
      />
      <NodeCard
        x={612}
        y={226}
        w={320}
        h={58}
        title={isZh ? '四层 TCP 透传负载均衡' : 'L4 TCP Passthrough LB'}
        lines={[
          isZh
            ? '仅转发原始加密字节流（LB 不持有私钥）'
            : 'Forwards raw TLS bytes (no cert on LB)',
        ]}
        tone="violet"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <Arrow
        x1={772}
        y1={284}
        x2={772}
        y2={328}
        tone="emerald"
        label={isZh ? '透传密文  :8883 / :8084' : 'Passthrough TLS  :8883 / :8084'}
      />
      <NodeCard
        x={612}
        y={330}
        w={320}
        h={54}
        title={isZh ? 'JMQX Broker 节点' : 'JMQX Broker Node'}
        lines={[
          isZh
            ? '终结 TLS 并直接校验客户端证书'
            : 'Terminates TLS with client cert auth',
        ]}
        tone="emerald"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />

      {/* Takeaway strip */}
      <NodeCard
        x={28}
        y={414}
        w={480}
        h={42}
        title={
          isZh
            ? '适用：证书集中管理、降低 Broker CPU 开销'
            : 'Best for: Centralized certs & lower broker CPU'
        }
        tone="sky"
        subtle
        accent="left"
        align="left"
        titleSize={10.8}
      />
      <NodeCard
        x={532}
        y={414}
        w={480}
        h={42}
        title={
          isZh
            ? '适用：零信任网络与设备端 mTLS 双向鉴权'
            : 'Best for: Zero-trust VPC & device mTLS auth'
        }
        tone="emerald"
        subtle
        accent="left"
        align="left"
        titleSize={10.8}
      />
    </DiagramFrame>
  );
}

function K8sGracefulDrain({isZh}: {isZh: boolean}) {
  return (
    <SequenceDiagram
      title={isZh ? 'Kubernetes 零停机优雅摘流流程' : 'Kubernetes Zero-Downtime Graceful Drain'}
      subtitle={
        isZh
          ? 'preStop 触发 drain → 探针摘除流量 → 限速下发 DISCONNECT 0x8B → 客户端平滑重连'
          : 'preStop triggers drain → LB removes pod → bounded DISCONNECT 0x8B → clean reconnect'
      }
      caption={
        isZh
          ? '通过限速下发 Reason Code 0x8B（Server shutting down），避免大规模设备在同一毫秒重连形成连接风暴。'
          : 'Rate-limiting DISCONNECT 0x8B (Server shutting down) prevents reconnect storms while migrating clients cleanly.'
      }
      actors={[
        {
          id: 'kube',
          label: 'Kubelet / EndpointSlice',
          sublabel: isZh ? '控制面与探针' : 'Control Plane',
          tone: 'sky',
        },
        {
          id: 'pod',
          label: 'JMQX Pod',
          sublabel: ':18081 / :1883',
          tone: 'emerald',
        },
        {
          id: 'lb',
          label: isZh ? '负载均衡器' : 'Load Balancer',
          sublabel: 'Service / Ingress',
          tone: 'violet',
        },
        {
          id: 'clients',
          label: isZh ? 'MQTT 客户端' : 'MQTT Clients',
          sublabel: isZh ? '活跃连接' : 'Active Sessions',
          tone: 'amber',
        },
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '阶段一 · 从负载均衡流量池摘除' : 'Phase 1 · Remove Pod from Rotation',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'kube',
          to: 'pod',
          label: 'preStop: POST /api/v2/node/drain',
          tone: 'sky',
        },
        {
          kind: 'self',
          actor: 'pod',
          label: isZh ? '节点状态切换为 DRAINING' : 'Set state = DRAINING',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'kube',
          to: 'pod',
          label: 'GET /readyz',
          dashed: true,
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'pod',
          to: 'kube',
          label: isZh ? '返回 503 DRAINING' : '503 DRAINING',
          dashed: true,
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'kube',
          to: 'lb',
          label: isZh ? '从 EndpointSlice 移除 Pod' : 'Remove pod from rotation',
          tone: 'violet',
        },
        {
          kind: 'note',
          actors: ['pod', 'lb'],
          label: isZh
            ? '负载均衡停止向摘流节点转发新连接'
            : 'LB stops sending new connections to draining pod',
          tone: 'sky',
        },
        {
          kind: 'divider',
          label: isZh ? '阶段二 · 限速迁移存量连接' : 'Phase 2 · Rate-Limited Client Migration',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'clients',
          to: 'pod',
          label: isZh ? '在途的新 CONNECT 请求' : 'In-flight new CONNECT',
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'pod',
          to: 'clients',
          label: isZh ? '拒绝新 CONNECT' : 'Refuse new CONNECT',
          dashed: true,
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'pod',
          to: 'clients',
          label: isZh ? '限速下发 DISCONNECT 0x8B' : 'DISCONNECT 0x8B (bounded rate)',
          sublabel: isZh ? '原因码：服务器即将关闭' : 'Reason: Server shutting down',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'clients',
          to: 'lb',
          label: isZh ? '重新连接至服务入口' : 'Reconnect cleanly',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'lb',
          to: 'clients',
          label: isZh ? '路由至健康 Pod' : 'Routed to healthy pods',
          dashed: true,
          tone: 'emerald',
        },
        {
          kind: 'note',
          actors: ['pod', 'clients'],
          label: isZh
            ? '存量连接平滑归零后 Pod 安全退出，无业务中断'
            : 'Pod exits cleanly once active connections drain to zero',
          tone: 'emerald',
        },
      ]}
    />
  );
}

function AdminConsoleSecurity({isZh}: {isZh: boolean}) {
  return (
    <DiagramFrame
      height={422}
      title={isZh ? '管理控制台与 REST API 安全防护链' : 'Admin Console & API Security Pipeline'}
      subtitle={
        isZh
          ? '从运维浏览器到 REST API v2 的多层纵深防御'
          : 'Defense-in-depth request pipeline on the :18081 admin listener'
      }
      caption={
        isZh
          ? '管理端口默认仅监听 127.0.0.1；若需远程运维，请叠加 SSH 隧道、VPN 或内网 TLS 反向代理。'
          : 'The admin listener binds to loopback 127.0.0.1 by default. Use SSH tunneling, VPN, or an internal TLS proxy for remote access.'
      }>
      {/* Operator Browser outside listener */}
      <NodeCard
        x={28}
        y={162}
        w={144}
        h={106}
        title={isZh ? '运维浏览器' : 'Operator Browser'}
        lines={isZh ? ['Admin 控制台', '或 curl / CLI'] : ['Web Console', 'or curl / CLI']}
        tone="neutral"
        accent="top"
        titleSize={12}
        lineSize={9.8}
      />

      <Arrow
        x1={172}
        y1={215}
        x2={222}
        y2={215}
        tone="sky"
        label="HTTPS"
        labelOffsetY={-16}
      />

      {/* JMQX Admin Listener zone */}
      <GroupZone
        x={208}
        y={96}
        w={804}
        h={224}
        label={isZh ? 'JMQX 管理监听端口（:18081）' : 'JMQX Admin Listener (:18081)'}
        badge={isZh ? '默认 127.0.0.1' : 'Loopback Default'}
        tone="sky"
      />

      <NodeCard
        x={224}
        y={152}
        w={164}
        h={126}
        badge={isZh ? '第 1 层' : 'GUARD 1'}
        title={isZh ? 'TLS 与 Host 校验' : 'TLS + Host Guard'}
        lines={
          isZh
            ? [':18081/admin/', 'HTTPS 传输加密', 'Host 请求头校验']
            : [':18081/admin/', 'HTTPS transport', 'Strict Host check']
        }
        tone="sky"
        accent="top"
        titleSize={11.6}
        lineSize={9.5}
      />
      <Arrow x1={388} y1={215} x2={412} y2={215} tone="violet" />

      <NodeCard
        x={414}
        y={152}
        w={164}
        h={126}
        badge={isZh ? '第 2 层' : 'GUARD 2'}
        title={isZh ? 'CSRF 防护' : 'CSRF Guard'}
        lines={
          isZh
            ? ['校验 Sec-Fetch-Site', '校验 Origin 请求头', '拦截跨站伪造请求']
            : ['Sec-Fetch-Site check', 'Origin header check', 'Blocks cross-site POST']
        }
        tone="violet"
        accent="top"
        titleSize={11.6}
        lineSize={9.5}
      />
      <Arrow x1={578} y1={215} x2={602} y2={215} tone="amber" />

      <NodeCard
        x={604}
        y={152}
        w={170}
        h={126}
        badge={isZh ? '第 3 层' : 'GUARD 3'}
        title={isZh ? '鉴权与限流' : 'Auth + Rate Limit'}
        lines={
          isZh
            ? ['PBKDF2 密码哈希', 'Token 会话校验', '源 IP 请求限流']
            : ['PBKDF2 password hash', 'Bearer / session token', 'Per-IP rate throttle']
        }
        tone="amber"
        accent="top"
        titleSize={11.6}
        lineSize={9.5}
      />
      <Arrow x1={774} y1={215} x2={798} y2={215} tone="emerald" />

      <NodeCard
        x={800}
        y={152}
        w={196}
        h={126}
        badge={isZh ? '目标服务' : 'HANDLER'}
        title={isZh ? 'REST API v2 与实时流' : 'REST API v2 & Stream'}
        lines={
          isZh
            ? ['集群与会话管理 API', '实时看板数据流推送', '完整安全响应头']
            : ['Cluster & session APIs', 'Live Dashboard Stream', 'Hardened HTTP headers']
        }
        tone="emerald"
        accent="top"
        titleSize={11.5}
        lineSize={9.5}
      />

      {/* Bottom security notes */}
      <NodeCard
        x={28}
        y={340}
        w={480}
        h={56}
        title={isZh ? '默认绑定回环地址（127.0.0.1:18081）' : 'Loopback Binding by Default (127.0.0.1)'}
        lines={[
          isZh
            ? '未显式更改监听地址时，外部网络无法直接访问'
            : 'Not reachable externally unless explicitly rebound',
        ]}
        tone="amber"
        subtle
        accent="left"
        align="left"
        titleSize={11.2}
        lineSize={9.5}
      />
      <NodeCard
        x={532}
        y={340}
        w={480}
        h={56}
        title={isZh ? '远程访问建议' : 'Recommended Remote Access'}
        lines={[
          isZh
            ? '使用 SSH 隧道、VPN 或内网 TLS 反向代理'
            : 'Expose via SSH tunnel, VPN, or internal TLS proxy',
        ]}
        tone="sky"
        subtle
        accent="left"
        align="left"
        titleSize={11.2}
        lineSize={9.5}
      />
    </DiagramFrame>
  );
}

function ObservabilityPipeline({isZh}: {isZh: boolean}) {
  return (
    <DiagramFrame
      height={434}
      title={isZh ? '可观测性数据流：指标监控与实时追踪' : 'Observability Pipeline: Metrics & Live Tracing'}
      subtitle={
        isZh
          ? 'Core 与 Replicant 节点的 :18081 端口同时驱动 Prometheus 监控告警与在线日志追踪'
          : 'Core & Replicant nodes (:18081) feed both Prometheus/Grafana and real-time trace streams'
      }
      legend={[
        {label: isZh ? '指标抓取' : 'Metrics', tone: 'amber'},
        {label: isZh ? '看板/告警' : 'Alert/UI', tone: 'emerald'},
        {label: isZh ? '实时追踪' : 'Tracing', tone: 'violet'},
      ]}
      caption={
        isZh
          ? '常规监控通过 15s 抓取 /metrics 聚合；排障时按需调用 /api/v2/traces，按 clientId 或 topic 实时过滤日志。'
          : 'Continuous monitoring scrapes /metrics every 15s; on-demand /api/v2/traces filters live logs by clientId or topic.'
      }>
      {/* Left Cluster Group */}
      <GroupZone
        x={28}
        y={94}
        w={224}
        h={314}
        label={isZh ? 'JMQX 集群（:18081）' : 'JMQX Cluster (:18081)'}
        tone="emerald"
      />
      <NodeCard
        x={44}
        y={144}
        w={192}
        h={98}
        badge=":18081"
        title={isZh ? 'Core 节点' : 'Core Nodes'}
        lines={
          isZh
            ? ['控制面与 Raft 状态', '集群级指标导出']
            : ['Control plane & Raft', 'Cluster-wide metrics']
        }
        tone="emerald"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />
      <NodeCard
        x={44}
        y={268}
        w={192}
        h={98}
        badge=":18081"
        title={isZh ? 'Replicant 节点' : 'Replicant Nodes'}
        lines={
          isZh
            ? ['连接会话与消息路由', '连接级指标导出']
            : ['Sessions & routing', 'Connection metrics']
        }
        tone="sky"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />

      {/* Branch arrows across open channel */}
      <Arrow
        x1={252}
        y1={178}
        x2={386}
        y2={178}
        tone="amber"
        label="/metrics"
        labelOffsetX={-6}
        labelOffsetY={-16}
      />
      <CurvedArrow
        d="M 252 316 C 298 316, 312 363, 386 363"
        tone="violet"
        label="/api/v2/traces"
        labelX={312}
        labelY={339}
      />

      {/* Top Track: Metrics */}
      <GroupZone
        x={372}
        y={94}
        w={640}
        h={182}
        label={isZh ? '通道一 · 指标监控与告警' : 'Top Track · Metrics & Alerting'}
        tone="amber"
      />
      <NodeCard
        x={388}
        y={132}
        w={174}
        h={98}
        badge={isZh ? '15s 抓取' : '15s SCRAPE'}
        title="Prometheus"
        lines={
          isZh
            ? ['定时拉取 /metrics', '聚合与存储时序数据']
            : ['Scrapes /metrics', 'Time-series storage']
        }
        tone="amber"
        accent="top"
        titleSize={12.4}
        lineSize={9.6}
      />
      <CurvedArrow
        d="M 562 172 C 602 172, 616 158, 664 158"
        tone="emerald"
        label="PromQL"
        labelX={614}
        labelY={146}
      />
      <CurvedArrow
        d="M 562 190 C 602 190, 616 234, 664 234"
        tone="rose"
        label={isZh ? '告警规则' : 'Alerts'}
        labelX={614}
        labelY={228}
      />
      <NodeCard
        x={666}
        y={126}
        w={328}
        h={64}
        title={isZh ? 'Grafana（12 张预设面板）' : 'Grafana (12 Panels)'}
        lines={
          isZh
            ? ['连接数、吞吐量、延迟、Raft 状态全景可视化']
            : ['Connections, throughput, latency & Raft health']
        }
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.5}
      />
      <NodeCard
        x={666}
        y={202}
        w={328}
        h={64}
        title="Alertmanager"
        lines={
          isZh
            ? ['阈值告警评估、去重静默与值班通知路由']
            : ['Firing alerts, grouping & on-call routing']
        }
        tone="rose"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.5}
      />

      {/* Bottom Track: Tracing */}
      <GroupZone
        x={372}
        y={298}
        w={640}
        h={110}
        label={isZh ? '通道二 · 实时日志追踪' : 'Bottom Track · Live Log Tracing'}
        tone="violet"
      />
      <NodeCard
        x={388}
        y={332}
        w={222}
        h={62}
        title="/api/v2/traces"
        lines={
          isZh
            ? ['按需启停的临时追踪任务']
            : ['On-demand trace sessions']
        }
        tone="violet"
        accent="left"
        align="left"
        titleSize={11.6}
        lineSize={9.4}
      />
      <Arrow
        x1={610}
        y1={363}
        x2={664}
        y2={363}
        tone="emerald"
        label={isZh ? '实时' : 'Live'}
        labelOffsetY={-16}
      />
      <NodeCard
        x={666}
        y={332}
        w={328}
        h={62}
        title={isZh ? '实时日志追踪' : 'Live Log Tracing'}
        lines={
          isZh
            ? ['按 clientId / topic 实时过滤报文生命周期']
            : ['Filter by clientId / topic in real time']
        }
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.5}
      />
    </DiagramFrame>
  );
}

function FailureDrillsMap({isZh}: {isZh: boolean}) {
  const drills = [
    {
      x: 28,
      pill: isZh ? '演练 1' : 'DRILL 1',
      badge: isZh ? '主节点容灾' : 'FAILOVER',
      tone: 'rose' as const,
      title: isZh ? 'Core Leader 宕机' : 'Core Leader Crash',
      lines: isZh
        ? [
            '强杀当前 Raft Leader',
            'electionTimeoutMs=1000ms',
            '剩余仲裁节点自动重选',
            '新 Leader 接管控制面',
          ]
        : [
            'Kill active Raft Leader',
            'electionTimeoutMs=1000ms',
            'Quorum elects new Leader',
            'Control plane auto-recovers',
          ],
      checkTitle: isZh ? '验收标准' : 'Pass Criterion',
      checkLines: isZh
        ? ['快速选出新 Leader', '集群写入持续可用']
        : ['Fast Leader re-election', 'Cluster stays writable'],
    },
    {
      x: 282,
      pill: isZh ? '演练 2' : 'DRILL 2',
      badge: isZh ? '离线恢复' : 'RECOVERY',
      tone: 'amber' as const,
      title: isZh ? 'Core 离线重启' : 'Core Offline Restart',
      lines: isZh
        ? [
            '停机期间持续写入变更',
            '重新拉起离线 Core 节点',
            '触发 Raft 快照安装',
            '重放 WAL 日志追平状态',
          ]
        : [
            'Stop 1 Core & write state',
            'Restart the offline Core',
            'Raft snapshot catch-up',
            'WAL replay aligns state',
          ],
      checkTitle: isZh ? '验收标准' : 'Pass Criterion',
      checkLines: isZh
        ? ['快照追平成功完成', '元数据与集群一致']
        : ['Snapshot install succeeds', 'Zero metadata drift'],
    },
    {
      x: 536,
      pill: isZh ? '演练 3' : 'DRILL 3',
      badge: isZh ? '网络分区' : 'PARTITION',
      tone: 'sky' as const,
      title: isZh ? 'Replicant 网络分区' : 'Replicant Partition',
      lines: isZh
        ? [
            '隔离单个 Replicant 节点',
            '<15s：增量日志重放',
            '>15s：清理失效会话',
            '不产生元数据脑裂',
          ]
        : [
            'Isolate a Replicant node',
            '<15s: delta log replay',
            '>15s: session cleanup',
            'No split-brain metadata',
          ],
      checkTitle: isZh ? '验收标准' : 'Pass Criterion',
      checkLines: isZh
        ? ['<15s 恢复零丢消息', '>15s 清理后干净重同步']
        : ['<15s zero message loss', '>15s clean resync'],
    },
    {
      x: 790,
      pill: isZh ? '演练 4' : 'DRILL 4',
      badge: isZh ? '滚动升级' : 'ROLLING OPS',
      tone: 'emerald' as const,
      title: isZh ? '优雅摘流迁移' : 'Graceful Drain',
      lines: isZh
        ? [
            'POST /api/v2/node/drain',
            '/readyz 返回 503',
            '限速发送 0x8B 断开码',
            '客户端迁往健康节点',
          ]
        : [
            'POST /api/v2/node/drain',
            '/readyz → 503 DRAINING',
            'DISCONNECT 0x8B sent',
            'Zero-loss client migration',
          ],
      checkTitle: isZh ? '验收标准' : 'Pass Criterion',
      checkLines: isZh
        ? ['存量连接平滑归零', '升级过程零丢消息']
        : ['Active conns reach 0', 'Zero failed deliveries'],
    },
  ];

  return (
    <DiagramFrame
      height={398}
      title={isZh ? '生产容灾演练路线图' : 'Production Failure Drills Roadmap'}
      subtitle={
        isZh
          ? '上线前按顺序验证的 4 个核心故障场景与恢复边界'
          : '4 staged chaos & operations drills to validate resilience before go-live'
      }
      caption={
        isZh
          ? '建议在预发布环境完整执行 4 项演练并记录 RTO/RPO 基线，再投入生产集群运行。'
          : 'Run all 4 drills in staging to verify recovery behavior and baseline RTO/RPO before production cutover.'
      }>
      {/* Horizontal progress rail */}
      <line
        x1={139}
        y1={106}
        x2={901}
        y2={106}
        stroke="var(--diag-line)"
        strokeOpacity="0.35"
        strokeWidth="2.5"
        strokeDasharray="6 4"
      />

      {drills.map((d, idx) => (
        <g key={d.pill}>
          {/* Step pill on rail */}
          <Pill
            x={d.x + 111}
            y={106}
            w={82}
            h={22}
            label={d.pill}
            tone={d.tone}
            fontSize={9.8}
            centered
          />
          {/* Vertical tick into card */}
          <line
            x1={d.x + 111}
            y1={117}
            x2={d.x + 111}
            y2={132}
            stroke={TONE_COLOR[d.tone].main}
            strokeWidth="1.8"
            strokeOpacity="0.6"
          />

          {/* Main drill card */}
          <NodeCard
            x={d.x}
            y={132}
            w={222}
            h={154}
            badge={d.badge}
            title={d.title}
            lines={d.lines}
            tone={d.tone}
            accent="top"
            titleSize={12}
            lineSize={9.7}
          />

          {/* Connector arrow to next stage */}
          {idx < drills.length - 1 && (
            <Arrow
              x1={d.x + 222}
              y1={209}
              x2={d.x + 252}
              y2={209}
              tone={drills[idx + 1].tone}
            />
          )}

          {/* Pass criterion card */}
          <NodeCard
            x={d.x}
            y={300}
            w={222}
            h={68}
            title={d.checkTitle}
            lines={d.checkLines}
            tone={d.tone}
            subtle
            accent="left"
            align="left"
            titleSize={10.8}
            lineSize={9.4}
          />
        </g>
      ))}
    </DiagramFrame>
  );
}

export const OPS_DIAGRAMS: Record<string, React.ComponentType<{isZh: boolean}>> = {
  'cluster-ports-topology': ClusterPortsTopology,
  'tls-lb-modes': TlsLbModes,
  'k8s-graceful-drain': K8sGracefulDrain,
  'admin-console-security': AdminConsoleSecurity,
  'observability-pipeline': ObservabilityPipeline,
  'failure-drills-map': FailureDrillsMap,
};
