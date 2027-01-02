import React, {type ReactNode} from 'react';
import {
  Arrow,
  CurvedArrow,
  DiagramFrame,
  FONT_SANS,
  GroupZone,
  NodeCard,
  Pill,
  SequenceDiagram,
} from '../primitives';

export function OverviewBigPicture({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={446}
      title={isZh ? 'JMQX 全景架构概览' : 'JMQX Big-Picture Overview'}
      subtitle={
        isZh
          ? '单二进制内置存储，连接海量设备、实时消息与业务系统'
          : 'Single binary with built-in storage connecting devices, messaging, and business systems'
      }
      ariaLabel={
        isZh
          ? 'JMQX 三列全景图：左侧物联网设备与应用，中间 JMQX 消息中心，右侧业务系统与数据存储'
          : 'Three-column JMQX panorama: IoT devices and apps on the left, JMQX Messaging Hub in the center, and business systems on the right'
      }>
      {/* Left column: Devices & Apps */}
      <GroupZone
        x={28}
        y={88}
        w={252}
        h={312}
        label={isZh ? '物联网设备与应用' : 'IoT Devices & Apps'}
        tone="sky"
      />
      <NodeCard
        x={44}
        y={130}
        w={220}
        h={74}
        title={isZh ? '传感器与终端' : 'Sensors'}
        lines={[isZh ? 'MQTT TCP / TLS 接入' : 'MQTT TCP / TLS']}
        tone="sky"
        accent="left"
        align="left"
      />
      <NodeCard
        x={44}
        y={222}
        w={220}
        h={74}
        title={isZh ? '车机与边缘网关' : 'Vehicles & Gateways'}
        lines={[isZh ? '弱网重连 · 批量上报' : 'Resilient uplink & batching']}
        tone="sky"
        accent="left"
        align="left"
      />
      <NodeCard
        x={44}
        y={314}
        w={220}
        h={74}
        title={isZh ? '手机与网页应用' : 'Mobile & Web Apps'}
        lines={[isZh ? 'WebSocket 实时订阅' : 'WebSocket 8083 / 8084']}
        tone="sky"
        accent="left"
        align="left"
      />

      {/* Center column: JMQX Messaging Hub */}
      <GroupZone
        x={360}
        y={88}
        w={320}
        h={312}
        label={isZh ? 'JMQX 消息中心' : 'JMQX Messaging Hub'}
        badge={isZh ? '单二进制' : 'Single Binary'}
        tone="emerald"
      />
      <NodeCard
        x={376}
        y={136}
        w={138}
        h={112}
        title={isZh ? '实时消息路由' : 'Real-time Routing'}
        lines={[isZh ? '发布订阅' : 'Pub / Sub &', isZh ? '共享订阅组' : 'Shared Groups']}
        tone="emerald"
        titleSize={11.6}
        lineSize={10}
      />
      <NodeCard
        x={526}
        y={136}
        w={138}
        h={112}
        title={isZh ? '内置持久化' : 'Built-in Storage'}
        lines={[isZh ? '离线与保留消息' : 'Offline & retained', isZh ? '零外部数据库' : 'No external DB']}
        tone="violet"
        titleSize={11.6}
        lineSize={10}
      />
      <NodeCard
        x={376}
        y={264}
        w={138}
        h={112}
        title={isZh ? '控制台与规则' : 'Console & Rules'}
        lines={[isZh ? '可视化运维界面' : 'Visual Web UI', isZh ? 'SQL 过滤与桥接' : 'SQL filter & sink']}
        tone="amber"
        titleSize={11.6}
        lineSize={10}
      />
      <NodeCard
        x={526}
        y={264}
        w={138}
        h={112}
        title={isZh ? '弹性集群' : 'Elastic Cluster'}
        lines={[isZh ? '核心节点仲裁' : 'HA Core quorum', isZh ? '复制节点扩容' : 'Replicant scale']}
        tone="sky"
        titleSize={11.6}
        lineSize={10}
      />

      {/* Right column: Business Systems */}
      <GroupZone
        x={760}
        y={88}
        w={252}
        h={312}
        label={isZh ? '业务系统与数据存储' : 'Your Business Systems'}
        tone="violet"
      />
      <NodeCard
        x={776}
        y={130}
        w={220}
        h={74}
        title={isZh ? '业务看板与应用' : 'Dashboards & Apps'}
        lines={[isZh ? '实时监控与可视化' : 'Live UI & telemetry']}
        tone="violet"
        accent="left"
        align="left"
      />
      <NodeCard
        x={776}
        y={222}
        w={220}
        h={74}
        title={isZh ? '数据库与 Kafka' : 'Databases & Kafka'}
        lines={[isZh ? '持久化与流式分析' : 'Storage & stream pipelines']}
        tone="violet"
        accent="left"
        align="left"
      />
      <NodeCard
        x={776}
        y={314}
        w={220}
        h={74}
        title={isZh ? '告警与 Webhook' : 'Alerting & Webhooks'}
        lines={[isZh ? '事件推送与异常通知' : 'HTTP push & notifications']}
        tone="amber"
        accent="left"
        align="left"
      />

      {/* Connecting Arrows */}
      <Arrow
        x1={280}
        y1={244}
        x2={356}
        y2={244}
        tone="sky"
        both
        label={isZh ? '双向收发' : 'Pub/Sub'}
        labelOffsetY={-16}
      />
      <Arrow
        x1={680}
        y1={244}
        x2={756}
        y2={244}
        tone="emerald"
        label={isZh ? '分发落库' : 'Deliver'}
        labelOffsetY={-16}
      />

      {/* Footer summary */}
      <text
        x={520}
        y={424}
        fontFamily={FONT_SANS}
        fontSize="10.5"
        fontWeight="500"
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        {isZh
          ? '一条消息从终端接入，即可同时完成实时推送、离线缓存与异构系统集成。'
          : 'A single device message fans out cleanly to live subscribers, offline queues, and external systems.'}
      </text>
    </DiagramFrame>
  );
}

export function MessageLifecycle({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={372}
      title={isZh ? '消息全生命周期流水线' : 'Message Lifecycle Pipeline'}
      subtitle={
        isZh
          ? '主链路低延迟投递，外部桥接异步解耦，互不阻塞'
          : 'Fast in-memory delivery stays isolated from asynchronous external bridges and sinks'
      }
      legend={[
        {label: isZh ? '主投递链路' : 'Main Path', tone: 'emerald'},
        {label: isZh ? '异步桥接' : 'Async Bridge', tone: 'amber', dashed: true},
      ]}>
      {/* Stage 1 */}
      <NodeCard
        x={28}
        y={170}
        w={164}
        h={106}
        badge={isZh ? '步骤 1' : 'STEP 1'}
        title={isZh ? '连接与认证' : 'Connect & Verify'}
        lines={['1883/8883/8083/8084', isZh ? '身份校验与会话建立' : 'Auth & session setup']}
        tone="sky"
        titleSize={11.4}
        lineSize={9.6}
      />

      {/* Stage 2 */}
      <NodeCard
        x={226}
        y={170}
        w={164}
        h={106}
        badge={isZh ? '步骤 2' : 'STEP 2'}
        title={isZh ? '安全检查' : 'Safety Check'}
        lines={[isZh ? '主题 ACL 权限校验' : 'Topic ACL check', isZh ? '配额与速率限制' : 'Quota & rate limit']}
        tone="amber"
        titleSize={11.4}
        lineSize={9.8}
      />

      {/* Stage 3 */}
      <NodeCard
        x={424}
        y={170}
        w={168}
        h={106}
        badge={isZh ? '步骤 3' : 'STEP 3'}
        title={isZh ? '路由与规则' : 'Route & Rules'}
        lines={[isZh ? '主题树高效匹配' : 'Topic trie matching', isZh ? 'SQL 规则引擎筛选' : 'SQL rule engine']}
        tone="emerald"
        titleSize={11.4}
        lineSize={9.8}
      />

      {/* Upper Branch: Stage 4 */}
      <NodeCard
        x={646}
        y={102}
        w={168}
        h={98}
        badge={isZh ? '步骤 4' : 'STEP 4'}
        title={isZh ? '在线 / 离线投递' : 'Live / Offline'}
        lines={['QoS 0 / 1 / 2', isZh ? '飞行窗口与重发' : 'Inflight & retry']}
        tone="emerald"
        titleSize={11.4}
        lineSize={9.8}
      />
      <NodeCard
        x={850}
        y={109}
        w={162}
        h={84}
        title={isZh ? '订阅客户端' : 'Subscribers'}
        lines={[isZh ? '实时低延迟推送' : 'Real-time fan-out']}
        tone="emerald"
        subtle
        titleSize={11.6}
        lineSize={9.8}
      />

      {/* Lower Branch: Stage 5 */}
      <NodeCard
        x={646}
        y={242}
        w={168}
        h={98}
        badge={isZh ? '步骤 5' : 'STEP 5'}
        title={isZh ? '异步桥接输出' : 'Async Bridges'}
        lines={[isZh ? '非阻塞内存缓冲' : 'Non-blocking queue', isZh ? '批量发送与重试' : 'Batching & retry']}
        tone="amber"
        titleSize={11.4}
        lineSize={9.8}
      />
      <NodeCard
        x={850}
        y={249}
        w={162}
        h={84}
        title={isZh ? 'Kafka / DB / HTTP' : 'Kafka / DB / HTTP'}
        lines={[isZh ? 'Webhook 与外部存储' : 'Webhooks & sinks']}
        tone="violet"
        subtle
        titleSize={11.2}
        lineSize={9.8}
      />

      {/* Arrows */}
      <Arrow x1={192} y1={223} x2={222} y2={223} tone="sky" />
      <Arrow x1={390} y1={223} x2={420} y2={223} tone="amber" />
      <CurvedArrow d="M 592 212 C 618 212, 618 151, 642 151" tone="emerald" />
      <CurvedArrow d="M 592 234 C 618 234, 618 291, 642 291" tone="amber" dashed />
      <Arrow x1={814} y1={151} x2={846} y2={151} tone="emerald" />
      <Arrow x1={814} y1={291} x2={846} y2={291} tone="amber" dashed />
    </DiagramFrame>
  );
}

export function ProtocolTakeover({isZh}: {isZh: boolean}): ReactNode {
  return (
    <SequenceDiagram
      title={isZh ? 'MQTT 5.0 会话接管时序' : 'MQTT 5.0 Session Takeover'}
      subtitle={
        isZh
          ? '相同 clientId 重连时，服务端显式告知旧连接且不触发遗嘱消息'
          : 'When a duplicate clientId connects, JMQX notifies the old client cleanly without firing its Will'
      }
      actors={[
        {
          id: 'old',
          label: isZh ? '旧客户端' : 'Old Client',
          sublabel: 'clientId=sensor-01',
          tone: 'amber',
        },
        {
          id: 'broker',
          label: isZh ? 'JMQX 服务端' : 'JMQX Broker',
          sublabel: 'MQTT 5.0',
          tone: 'emerald',
        },
        {
          id: 'new',
          label: isZh ? '新客户端' : 'New Client',
          sublabel: 'clientId=sensor-01',
          tone: 'sky',
        },
      ]}
      steps={[
        {
          kind: 'msg',
          from: 'old',
          to: 'broker',
          label: 'CONNECT (sensor-01)',
          sublabel: isZh ? 'CleanStart=false，已注册遗嘱' : 'CleanStart=false, Will registered',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'old',
          label: 'CONNACK (0x00)',
          sublabel: isZh ? '旧会话建立成功' : 'Initial session active',
          tone: 'emerald',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh ? '新实例携相同 clientId 接入' : 'New instance connects with same clientId',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'new',
          to: 'broker',
          label: 'CONNECT (sensor-01)',
          sublabel: isZh ? '触发会话接管流程' : 'Triggers session takeover',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'old',
          label: 'DISCONNECT (0x8E)',
          sublabel: isZh ? '原因码：Session Taken Over' : 'Reason: Session Taken Over',
          tone: 'rose',
        },
        {
          kind: 'self',
          actor: 'old',
          label: isZh ? '断开连接（不发遗嘱）' : 'Close cleanly (no Will)',
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'new',
          label: 'CONNACK (SP=1)',
          sublabel: isZh ? '继承原会话与订阅列表' : 'Continues existing session & subs',
          tone: 'emerald',
          dashed: true,
        },
        {
          kind: 'note',
          actors: ['broker', 'new'],
          label: isZh ? '消息在新连接上无缝继续投递' : 'Traffic continues seamlessly on the new client',
          tone: 'emerald',
        },
      ]}
    />
  );
}

export function RollingUpgrade({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={322}
      title={isZh ? '集群零停机滚动升级流程' : 'Zero-Downtime Rolling Upgrade'}
      subtitle={
        isZh
          ? '先升级无状态边缘节点，再逐台更新 Core 从节点与主节点'
          : 'Roll Replicant nodes first, then Core followers one by one, and the Core leader last'
      }>
      <NodeCard
        x={28}
        y={108}
        w={222}
        h={144}
        badge={isZh ? '步骤 1' : 'STEP 1'}
        title={isZh ? '升级前检查' : 'Pre-flight Check'}
        lines={[
          isZh ? '备份配置与状态目录' : 'Backup config & data',
          isZh ? '确认 uid 1000 权限' : 'Verify uid 1000 perms',
          isZh ? '核查 Raft 仲裁健康' : 'Check Raft quorum',
        ]}
        tone="sky"
        titleSize={12}
        lineSize={10.2}
      />
      <NodeCard
        x={282}
        y={108}
        w={222}
        h={144}
        badge={isZh ? '步骤 2' : 'STEP 2'}
        title={isZh ? '升级复制节点' : 'Upgrade Replicants'}
        lines={[
          isZh ? '下发 0x8B 排空信号' : 'Drain with 0x8B code',
          isZh ? '客户端快速重连切换' : 'Clients fast-reconnect',
          isZh ? '按批次滚动替换' : 'Roll batch by batch',
        ]}
        tone="amber"
        titleSize={12}
        lineSize={10.2}
      />
      <NodeCard
        x={536}
        y={108}
        w={222}
        h={144}
        badge={isZh ? '步骤 3' : 'STEP 3'}
        title={isZh ? '核心从节点' : 'Core Followers'}
        lines={[
          isZh ? '一次仅重启一台节点' : 'One follower at a time',
          isZh ? '等待 Raft 日志追平' : 'Wait for log catch-up',
          isZh ? '确认健康检查通过' : 'Verify node Ready',
        ]}
        tone="violet"
        titleSize={12}
        lineSize={10.2}
      />
      <NodeCard
        x={790}
        y={108}
        w={222}
        h={144}
        badge={isZh ? '步骤 4' : 'STEP 4'}
        title={isZh ? '核心主节点' : 'Core Leader'}
        lines={[
          isZh ? '平稳让出主节点角色' : 'Graceful step-down',
          isZh ? '自动选举新主节点' : 'Auto-elect new leader',
          isZh ? '核对监控指标与流量' : 'Verify metrics & load',
        ]}
        tone="emerald"
        titleSize={12}
        lineSize={10.2}
      />

      <Arrow x1={250} y1={180} x2={278} y2={180} tone="sky" />
      <Arrow x1={504} y1={180} x2={532} y2={180} tone="amber" />
      <Arrow x1={758} y1={180} x2={786} y2={180} tone="violet" />

      <Pill
        x={520}
        y={284}
        h={24}
        label={
          isZh
            ? '安全红线：切勿同时重启两台 Core 节点，始终保持多数派在线'
            : 'Safety Rule: Never restart two Core nodes simultaneously — always keep quorum'
        }
        tone="emerald"
        fontSize={10}
        centered
      />
    </DiagramFrame>
  );
}

export const INTRO_DIAGRAMS: Record<string, React.ComponentType<{isZh: boolean}>> = {
  'overview-big-picture': OverviewBigPicture,
  'message-lifecycle': MessageLifecycle,
  'protocol-takeover': ProtocolTakeover,
  'rolling-upgrade': RollingUpgrade,
};
