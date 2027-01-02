import React, {type ReactNode} from 'react';
import {
  Arrow,
  CurvedArrow,
  DiagramFrame,
  FONT_SANS,
  NodeCard,
  Pill,
} from '../primitives';

export function DeployOptions({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={346}
      title={isZh ? '三种部署方式对比' : 'Three Ways to Deploy JMQX'}
      subtitle={
        isZh
          ? '按场景选择最顺手的运行形态，数据格式与核心能力完全一致'
          : 'Choose the footprint that fits your environment — identical protocol and data model everywhere'
      }>
      <NodeCard
        x={28}
        y={96}
        w={312}
        h={168}
        badge={isZh ? '最快 · 30秒' : 'FASTEST · 30S'}
        title={isZh ? 'Docker 容器' : 'Docker'}
        lines={[
          isZh ? '单条命令即可启动' : 'Single command startup',
          isZh ? '映射 1883 / 8083 / 18081' : 'Ports 1883 / 8083 / 18081',
          isZh ? '命名卷持久化本地数据' : 'Named volume persistence',
          isZh ? '适合快速体验与开发测试' : 'Ideal for demos & local dev',
        ]}
        tone="emerald"
        titleSize={13}
        lineSize={10.5}
      />

      <NodeCard
        x={364}
        y={96}
        w={312}
        h={168}
        badge={isZh ? '生产高可用' : 'PRODUCTION HA'}
        title="Helm / Kubernetes"
        lines={[
          isZh ? '集群节点自动发现组网' : 'Auto peer discovery',
          isZh ? 'Core + Replicant 分层扩缩' : 'HA Core + Replicant',
          isZh ? '内置 ServiceMonitor 监控' : 'Built-in ServiceMonitor',
          isZh ? '适合云原生生产集群' : 'Ideal for cloud clusters',
        ]}
        tone="sky"
        titleSize={13}
        lineSize={10.5}
      />

      <NodeCard
        x={700}
        y={96}
        w={312}
        h={168}
        badge={isZh ? '物理机 / 虚机' : 'BARE METAL / VM'}
        title="JDK 25 Fat JAR"
        lines={[
          isZh ? '物理机或虚拟机直接运行' : 'Bare metal or VM host',
          isZh ? '零外部数据库依赖' : 'Zero external database',
          isZh ? 'ZGC 极低停顿回收' : 'Low-pause ZGC tuning',
          isZh ? '适合边缘网关与传统部署' : 'Ideal for edge & VMs',
        ]}
        tone="violet"
        titleSize={13}
        lineSize={10.5}
      />

      {/* Bottom port summary bar */}
      <rect
        x={28}
        y={282}
        width={984}
        height={44}
        rx={10}
        fill="var(--diag-zone-bg)"
        stroke="var(--diag-zone-border)"
        strokeWidth="1.1"
      />
      <text
        x={48}
        y={308}
        fontFamily={FONT_SANS}
        fontSize="11.2"
        fontWeight="700"
        fill="var(--diag-text-muted)">
        {isZh ? '默认访问端口' : 'Default Ports'}
      </text>
      <Pill x={208} y={292} w={172} h={24} label="1883 · TCP" tone="emerald" fontSize={10} mono />
      <Pill x={408} y={292} w={172} h={24} label="8883 · TLS" tone="sky" fontSize={10} mono />
      <Pill x={608} y={292} w={172} h={24} label="8083 · WS" tone="violet" fontSize={10} mono />
      <Pill x={808} y={292} w={184} h={24} label="18081 · Console" tone="amber" fontSize={10} mono />
    </DiagramFrame>
  );
}

export function PubSubBasics({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={392}
      title={isZh ? '发布 / 订阅解耦原理' : 'Publish / Subscribe Decoupling'}
      subtitle={
        isZh
          ? '发送方只向主题发布一次，JMQX 自动同时投递给所有订阅者'
          : 'The publisher sends once to a topic — JMQX fans out to every matching subscriber'
      }>
      {/* Publisher */}
      <NodeCard
        x={28}
        y={156}
        w={196}
        h={96}
        badge={isZh ? '发布者' : 'PUBLISHER'}
        title={isZh ? '温度传感器' : 'Temperature Sensor'}
        lines={[
          isZh ? '只需发送一次消息' : 'Publishes once',
          isZh ? '不关心谁在接收' : 'No subscriber list',
        ]}
        tone="sky"
        titleSize={12}
        lineSize={10.2}
      />

      {/* Arrow & topic pill */}
      <Arrow x1={224} y1={204} x2={396} y2={204} tone="sky" />
      <Pill
        x={310}
        y={180}
        h={22}
        label="factory/line-1/temp"
        tone="sky"
        fontSize={9.6}
        mono
        centered
      />
      <text
        x={310}
        y={224}
        fontFamily={FONT_SANS}
        fontSize="10"
        fontWeight="500"
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        {isZh ? '仅发布 1 次' : 'Publish 1×'}
      </text>

      {/* Broker Hub */}
      <NodeCard
        x={400}
        y={136}
        w={220}
        h={136}
        badge={isZh ? '消息中心' : 'BROKER'}
        title="JMQX"
        lines={[
          isZh ? '按主题精确或通配匹配' : 'Matches topic filters',
          isZh ? '并行复制给所有订阅方' : 'Copies to each listener',
          isZh ? '收发两端完全解耦' : 'Zero direct coupling',
        ]}
        tone="emerald"
        titleSize={14}
        lineSize={10.2}
      />

      {/* Subscribers */}
      <NodeCard
        x={778}
        y={96}
        w={234}
        h={68}
        title={isZh ? '手机应用' : 'Mobile App'}
        lines={[isZh ? '实时推送温度告警' : 'Receives instant alerts']}
        tone="violet"
        accent="left"
        align="left"
      />
      <NodeCard
        x={778}
        y={176}
        w={234}
        h={68}
        title={isZh ? '运维大屏' : 'Ops Dashboard'}
        lines={[isZh ? '实时刷新监控曲线' : 'Updates live charts']}
        tone="amber"
        accent="left"
        align="left"
      />
      <NodeCard
        x={778}
        y={256}
        w={234}
        h={68}
        title={isZh ? '数据归档' : 'Data Archive'}
        lines={[isZh ? '写入数据库长期留存' : 'Stores history in DB']}
        tone="neutral"
        accent="left"
        align="left"
      />

      {/* Fan-out curved arrows */}
      <CurvedArrow
        d="M 620 180 C 696 180, 700 130, 774 130"
        tone="violet"
        label={isZh ? '副本 1' : 'Copy 1'}
        labelX={696}
        labelY={138}
      />
      <CurvedArrow
        d="M 620 204 C 696 204, 700 210, 774 210"
        tone="amber"
        label={isZh ? '副本 2' : 'Copy 2'}
        labelX={696}
        labelY={191}
      />
      <CurvedArrow
        d="M 620 228 C 696 228, 700 290, 774 290"
        tone="neutral"
        label={isZh ? '副本 3' : 'Copy 3'}
        labelX={696}
        labelY={272}
      />

      {/* Highlight banner */}
      <Pill
        x={520}
        y={356}
        h={24}
        label={
          isZh
            ? '核心优势：发布者无需知道谁在监听，新增业务无需改动传感器代码'
            : "Publisher doesn't need to know who is listening — add new apps without touching sensors"
        }
        tone="emerald"
        fontSize={10}
        centered
      />
    </DiagramFrame>
  );
}

export function E2eTutorialFlow({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={316}
      title={isZh ? '端到端快速教程链路' : 'End-to-End Tutorial Flow'}
      subtitle={
        isZh
          ? '一条设备消息依次通过认证授权与 SQL 规则筛选，同时触发告警和实时订阅'
          : 'A device message passes auth and ACL checks, triggers a SQL rule, and reaches both sinks'
      }>
      <NodeCard
        x={28}
        y={132}
        w={186}
        h={110}
        badge={isZh ? '设备端' : 'DEVICE'}
        title="device-01"
        lines={['MQTT 5.0 publish', '{"temp": 85}']}
        tone="sky"
        titleSize={12.4}
        lineSize={10}
        monoLine
      />

      <NodeCard
        x={274}
        y={132}
        w={198}
        h={110}
        badge={isZh ? '安全层' : 'SECURITY'}
        title={isZh ? '认证与文件 ACL' : 'Auth & File ACL'}
        lines={[isZh ? '校验凭证与主题权限' : 'Verify topic access', 'defaultAllow: false']}
        tone="amber"
        titleSize={12}
        lineSize={10}
      />

      <NodeCard
        x={532}
        y={132}
        w={198}
        h={110}
        badge={isZh ? '规则引擎' : 'RULE ENGINE'}
        title={isZh ? 'SQL 规则引擎' : 'SQL Rule Engine'}
        lines={[isZh ? '匹配传感器上报主题' : 'Filter sensor topic', 'WHERE temp > 80']}
        tone="emerald"
        titleSize={12}
        lineSize={10}
      />

      <NodeCard
        x={814}
        y={96}
        w={198}
        h={82}
        badge={isZh ? '告警推送' : 'ALERT'}
        title={isZh ? 'Webhook 告警' : 'Webhook Alert'}
        lines={['HTTP POST /alert']}
        tone="rose"
        titleSize={11.8}
        lineSize={10}
        monoLine
      />

      <NodeCard
        x={814}
        y={198}
        w={198}
        h={82}
        badge={isZh ? '实时订阅' : 'SUBSCRIBER'}
        title={isZh ? '订阅应用' : 'Subscriber App'}
        lines={[isZh ? '接收原始设备消息' : 'Live topic stream']}
        tone="violet"
        titleSize={11.8}
        lineSize={10}
      />

      <Arrow
        x1={214}
        y1={187}
        x2={270}
        y2={187}
        tone="sky"
        label="temp=85"
        labelOffsetY={-16}
      />
      <Arrow
        x1={472}
        y1={187}
        x2={528}
        y2={187}
        tone="amber"
        label={isZh ? '放行' : 'Allow'}
        labelOffsetY={-16}
      />
      <CurvedArrow d="M 730 174 C 770 174, 774 137, 810 137" tone="rose" />
      <CurvedArrow d="M 730 200 C 770 200, 774 239, 810 239" tone="violet" />
    </DiagramFrame>
  );
}

export const QUICKSTART_DIAGRAMS: Record<string, React.ComponentType<{isZh: boolean}>> = {
  'deploy-options': DeployOptions,
  'pubsub-basics': PubSubBasics,
  'e2e-tutorial-flow': E2eTutorialFlow,
};
