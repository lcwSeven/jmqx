import type {ReactNode} from 'react';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import {
  DiagramFrame,
  GroupZone,
  NodeCard,
  Arrow,
  FONT_SANS,
  TONE_COLOR,
} from '../DocDiagram/primitives';

export default function HomeBusinessDiagram(): ReactNode {
  const {i18n} = useDocusaurusContext();
  const isZh = i18n.currentLocale === 'zh-Hans';

  const values = isZh
    ? [
        {title: '纯 Java 架构', desc: 'Java 团队轻松掌控与二次开发', tone: 'emerald' as const},
        {title: '零外部依赖', desc: '单包即启，无需提前搭数据库', tone: 'sky' as const},
        {title: '标准 MQTT 协议', desc: '主流硬件、网关与 SDK 全面兼容', tone: 'violet' as const},
        {title: '开源自主可控', desc: 'Apache 2.0 协议，私有化与云通用', tone: 'amber' as const},
      ]
    : [
        {title: 'Pure Java Stack', desc: 'Easy for Java teams to own & extend', tone: 'emerald' as const},
        {title: 'Zero External DB', desc: 'Runs out of the box with built-in storage', tone: 'sky' as const},
        {title: 'Standard MQTT', desc: 'Works with standard devices & SDKs', tone: 'violet' as const},
        {title: 'Apache 2.0 OSS', desc: 'No lock-in, deploy on-prem or cloud', tone: 'amber' as const},
      ];

  return (
    <DiagramFrame
      width={1120}
      height={548}
      title={
        isZh
          ? 'JMQX 物联网消息平台 · 业务全景架构'
          : 'JMQX IoT Messaging Platform — Business Architecture'
      }
      subtitle={
        isZh
          ? '连接万千终端设备与企业业务系统，提供一站式实时通信、数据流转与可视化运维'
          : 'Connect devices and enterprise apps with real-time messaging, data routing, and visual ops'
      }
      legend={
        isZh
          ? [
              {label: '设备双向通信', tone: 'sky'},
              {label: '消息分发与集成', tone: 'violet'},
            ]
          : [
              {label: 'Device Messaging', tone: 'sky'},
              {label: 'Data Integration', tone: 'violet'},
            ]
      }
      ariaLabel={
        isZh
          ? 'JMQX 物联网消息平台业务全景架构图'
          : 'JMQX IoT messaging platform business architecture diagram'
      }>
      {/* Left Zone: Connected Devices & Apps */}
      <GroupZone
        x={28}
        y={84}
        w={256}
        h={356}
        label={isZh ? '业务接入终端' : 'Connected Devices & Apps'}
        tone="sky"
      />
      <NodeCard
        x={44}
        y={118}
        w={224}
        h={68}
        title={isZh ? '智能网联汽车' : 'Connected Vehicles'}
        lines={[isZh ? '位置上报 · 远程控车 · OTA 状态' : 'Telemetry · Remote ctrl · OTA']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={44}
        y={198}
        w={224}
        h={68}
        title={isZh ? '工业制造与能源' : 'Industrial & Energy'}
        lines={[isZh ? '产线传感 · 设备告警 · 储能采集' : 'Factory sensors · Alarms · Grids']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={44}
        y={278}
        w={224}
        h={68}
        title={isZh ? '智慧家居与楼宇' : 'Smart Home & Buildings'}
        lines={[isZh ? '设备联动 · 环境感知 · 门禁照明' : 'Automation · Lighting · Access']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={44}
        y={358}
        w={224}
        h={68}
        title={isZh ? '手机 App 与 Web' : 'Mobile & Web Apps'}
        lines={[isZh ? '实时控制 · 状态推送 · 双向互动' : 'Live dashboards · Push · Control']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />

      {/* Center Zone: JMQX Platform (2x2) */}
      <GroupZone
        x={338}
        y={84}
        w={444}
        h={356}
        label={isZh ? 'JMQX 物联网消息平台' : 'JMQX IoT Messaging Platform'}
        badge={isZh ? '开箱即用' : 'All-in-One'}
        tone="emerald"
      />
      <NodeCard
        x={356}
        y={130}
        w={198}
        h={126}
        badge={isZh ? '连接层' : 'Connect'}
        title={isZh ? '海量设备实时连接' : 'Real-Time Connectivity'}
        lines={
          isZh
            ? ['稳定承载百万级长连接', '断网重连，离线消息不丢']
            : ['Stable long-lived sessions', 'Reliable offline recovery']
        }
        tone="emerald"
        accent="top"
        titleSize={12.8}
        lineSize={10.2}
      />
      <NodeCard
        x={566}
        y={130}
        w={198}
        h={126}
        badge={isZh ? '安全层' : 'Security'}
        title={isZh ? '安全认证与权限管控' : 'Security & Access'}
        lines={
          isZh
            ? ['设备身份校验与主题隔离', '异常流量限流与黑名单保护']
            : ['Device auth & topic ACL', 'Traffic guard & blocklist']
        }
        tone="sky"
        accent="top"
        titleSize={12.8}
        lineSize={10.2}
      />
      <NodeCard
        x={356}
        y={274}
        w={198}
        h={126}
        badge={isZh ? '数据层' : 'Route'}
        title={isZh ? '数据清洗与智能路由' : 'Filtering & Routing'}
        lines={
          isZh
            ? ['SQL 实时筛选与格式转换', '按业务规则精准分发数据']
            : ['Real-time SQL transforms', 'Flexible rule-based routing']
        }
        tone="violet"
        accent="top"
        titleSize={12.8}
        lineSize={10.2}
      />
      <NodeCard
        x={566}
        y={274}
        w={198}
        h={126}
        badge={isZh ? '可靠层' : 'Scale'}
        title={isZh ? '高可用与弹性扩展' : 'HA & Elastic Scale'}
        lines={
          isZh
            ? ['单机起步，按需平滑扩集群', '节点故障自动容灾与恢复']
            : ['Single node to HA cluster', 'Automatic failover & scale']
        }
        tone="amber"
        accent="top"
        titleSize={12.8}
        lineSize={10.2}
      />

      {/* Right Zone: Enterprise Systems & Ops */}
      <GroupZone
        x={836}
        y={84}
        w={256}
        h={356}
        label={isZh ? '企业业务系统与运维' : 'Enterprise Systems & Ops'}
        tone="violet"
      />
      <NodeCard
        x={852}
        y={118}
        w={224}
        h={68}
        title={isZh ? '大数据与流处理' : 'Streaming & Analytics'}
        lines={[isZh ? 'Kafka / RocketMQ 实时分析' : 'Kafka / RocketMQ & BI']}
        tone="violet"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={852}
        y={198}
        w={224}
        h={68}
        title={isZh ? '业务数据库' : 'Business Databases'}
        lines={[isZh ? 'PostgreSQL / MySQL 持久化' : 'PostgreSQL / MySQL storage']}
        tone="violet"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={852}
        y={278}
        w={224}
        h={68}
        title={isZh ? '告警与业务微服务' : 'Alerts & Microservices'}
        lines={[isZh ? 'Webhook 推送 · Java 插件' : 'Webhooks · Java plugins']}
        tone="violet"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />
      <NodeCard
        x={852}
        y={358}
        w={224}
        h={68}
        title={isZh ? '内置可视化运维台' : 'Built-In Visual Console'}
        lines={[isZh ? '设备监控 · 消息追踪 · 规则' : 'Tracing · Ops · Prometheus']}
        tone="amber"
        accent="left"
        align="left"
        titleSize={12.4}
        lineSize={10}
      />

      {/* Connectors */}
      <Arrow
        x1={284}
        y1={262}
        x2={336}
        y2={262}
        tone="sky"
        both
        label={isZh ? 'MQTT / WS' : 'MQTT / WS'}
        labelOffsetY={-20}
      />
      <Arrow
        x1={782}
        y1={262}
        x2={834}
        y2={262}
        tone="violet"
        label={isZh ? '实时分发' : 'Route'}
        labelOffsetY={-20}
      />

      {/* Bottom Value Bar */}
      <rect
        x={28}
        y={460}
        width={1064}
        height={64}
        rx="12"
        fill="var(--diag-card-subtle)"
        stroke="var(--diag-card-border)"
        strokeWidth="1"
      />
      {values.map((item, idx) => {
        const bx = 46 + idx * 260;
        const c = TONE_COLOR[item.tone];
        return (
          <g key={idx}>
            {idx > 0 && (
              <line
                x1={bx - 14}
                y1={474}
                x2={bx - 14}
                y2={510}
                stroke="var(--diag-divider)"
                strokeWidth="1"
              />
            )}
            <circle cx={bx + 8} cy={483} r={4.5} fill={c.main} />
            <text
              x={bx + 20}
              y={487}
              fontFamily={FONT_SANS}
              fontSize="12"
              fontWeight="700"
              fill="var(--diag-text)">
              {item.title}
            </text>
            <text
              x={bx + 20}
              y={506}
              fontFamily={FONT_SANS}
              fontSize="10.2"
              fontWeight="450"
              fill="var(--diag-text-muted)">
              {item.desc}
            </text>
          </g>
        );
      })}
    </DiagramFrame>
  );
}
