import React from 'react';
import {
  Arrow,
  CurvedArrow,
  DiagramFrame,
  FONT_MONO,
  FONT_SANS,
  GroupZone,
  NodeCard,
  Pill,
  SequenceDiagram,
  TONE_COLOR,
  useDiagramUid,
} from '../primitives';

type DiagramProps = {isZh: boolean};

const DomainModelMap: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <DiagramFrame
      height={428}
      title={isZh ? 'JMQX 核心领域模型总览' : 'JMQX Core Domain Model'}
      subtitle={
        isZh
          ? '5 大核心抽象串联边缘接入、代理服务与集群协同'
          : 'Five core abstractions spanning edge access, broker services, and clustering'
      }
      legend={[
        {label: isZh ? '数据流' : 'Data flow', tone: 'emerald'},
        {label: isZh ? '状态存储' : 'State store', tone: 'violet'},
        {label: isZh ? '控制同步' : 'Control sync', tone: 'sky', dashed: true},
      ]}
      caption={
        isZh
          ? '主题与消息在边缘直接匹配转发；会话、保留消息与离线队列由内置持久化与 Core 仲裁保障。'
          : 'Topics and messages route directly at the edge; sessions, retained state, and offline queues rely on built-in persistence and Core quorum.'
      }>
      {/* Tier 1: Edge Access */}
      <GroupZone
        x={28}
        y={86}
        w={290}
        h={314}
        label={isZh ? '边缘接入层' : 'Edge Access'}
        badge="MQTT 3.1.1 / 5.0"
        tone="emerald"
      />
      <NodeCard
        x={44}
        y={128}
        w={258}
        h={76}
        title={isZh ? '主题与订阅 (Topic & Sub)' : 'Topic & Subscription'}
        lines={
          isZh
            ? ['层级分隔符 / · 通配符 + 与 #', '共享订阅负载均衡 · $SYS 隔离']
            : ['Hierarchy / · Wildcards + and #', 'Shared subs · $SYS isolation']
        }
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.9}
      />
      <NodeCard
        x={44}
        y={218}
        w={258}
        h={76}
        title={isZh ? '消息与 QoS (Message & QoS)' : 'Message & QoS'}
        lines={
          isZh
            ? ['QoS 0 / 1 / 2 投递契约', 'Payload · 属性 · 过期时间']
            : ['QoS 0 / 1 / 2 delivery tiers', 'Payload · MQTT 5.0 properties']
        }
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.9}
      />
      <NodeCard
        x={44}
        y={308}
        w={258}
        h={76}
        title={isZh ? '客户端与会话 (Client & Session)' : 'Client & Session'}
        lines={
          isZh
            ? ['clientId 唯一标识与顶号接管', 'Clean / Persistent · Keep-Alive']
            : ['Unique clientId & atomic takeover', 'Clean / Persistent · Keep-Alive']
        }
        tone="violet"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.9}
      />

      {/* Tier 2: Broker Services */}
      <GroupZone
        x={372}
        y={86}
        w={296}
        h={314}
        label={isZh ? '代理核心服务' : 'Broker Services'}
        badge={isZh ? '引擎' : 'Engine'}
        tone="violet"
      />
      <NodeCard
        x={388}
        y={132}
        w={264}
        h={106}
        badge={isZh ? '事件与策略' : 'EVENTS & RULES'}
        title={isZh ? '保留消息 / 遗嘱 / SQL 规则' : 'Retained & Will / SQL Rules'}
        lines={
          isZh
            ? ['Retained：订阅即收最新状态', 'Will：异常掉线自动发布告警', 'SQL 规则：过滤、转换与桥接']
            : ['Retained: latest state on subscribe', 'Will: LWT published on drop', 'SQL rules: filter, transform, bridge']
        }
        tone="amber"
        accent="top"
        titleSize={11.6}
        lineSize={9.8}
      />
      <NodeCard
        x={388}
        y={266}
        w={264}
        h={106}
        badge={isZh ? '状态保障' : 'DURABILITY'}
        title={isZh ? '内置持久化存储' : 'Built-in Persistence'}
        lines={
          isZh
            ? ['持久会话元数据与订阅关系', '离线 QoS 1/2 队列（上限 1000）', 'Inflight 重试与 Retained 状态']
            : ['Persistent session & subscriptions', 'Offline QoS 1/2 queue (up to 1000)', 'Inflight retries & retained state']
        }
        tone="violet"
        accent="top"
        titleSize={11.6}
        lineSize={9.8}
      />

      {/* Tier 3: Cluster Layer */}
      <GroupZone
        x={722}
        y={86}
        w={290}
        h={314}
        label={isZh ? '集群协同层' : 'Cluster Topology'}
        badge="Core + Rep"
        tone="sky"
      />
      <NodeCard
        x={738}
        y={132}
        w={258}
        h={106}
        badge={isZh ? '控制面 · 仲裁' : 'CONTROL PLANE'}
        title={isZh ? 'Core Quorum (7800 / 17800)' : 'Core Quorum (7800 / 17800)'}
        lines={
          isZh
            ? ['17800：Multi-Raft 共识复制', '7800：路由增量同步与回放', '会话归属权原子变更与选主']
            : ['17800: Multi-Raft consensus log', '7800: metadata sync & replay', 'Atomic session ownership & leader']
        }
        tone="sky"
        accent="top"
        titleSize={11.6}
        lineSize={9.8}
      />
      <NodeCard
        x={738}
        y={266}
        w={258}
        h={106}
        badge={isZh ? '数据面 · 直连' : 'DATA PLANE'}
        title={isZh ? 'Direct Peer Forward (7900)' : 'Direct Peer Forward (7900)'}
        lines={
          isZh
            ? ['节点本地路由副本零跳查找', '7900：节点间点对点直接转发', '每对节点 4 条条带化连接通道']
            : ['Zero-Core-hop local route lookup', '7900: peer-to-peer direct forward', '4 striped connections per peer']
        }
        tone="emerald"
        accent="top"
        titleSize={11.6}
        lineSize={9.8}
      />

      {/* Connectors Tier 1 -> Tier 2 */}
      <Arrow x1={302} y1={166} x2={384} y2={166} tone="emerald" />
      <Arrow x1={302} y1={240} x2={384} y2={212} tone="emerald" />
      <Arrow x1={302} y1={270} x2={384} y2={292} tone="violet" />
      <Arrow x1={302} y1={346} x2={384} y2={346} tone="violet" />

      {/* Connectors Tier 2 <-> Tier 3 */}
      <Arrow x1={652} y1={185} x2={734} y2={185} tone="sky" dashed both />
      <Arrow x1={652} y1={319} x2={734} y2={319} tone="emerald" both />
    </DiagramFrame>
  );
};

const SessionLifecycle: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <DiagramFrame
      height={468}
      title={isZh ? '会话生命周期对比' : 'Session Lifecycle Comparison'}
      subtitle={
        isZh
          ? 'Clean Session（断开即清）与 Persistent Session（保订阅、缓离线）的核心差异'
          : 'Clean Session (ephemeral) vs Persistent Session (retained subscriptions & offline queue)'
      }
      legend={[
        {label: isZh ? '丢弃' : 'Dropped', tone: 'rose'},
        {label: isZh ? '缓冲恢复' : 'Buffered', tone: 'emerald'},
      ]}
      caption={
        isZh
          ? 'MQTT 3.1.1 通过 CleanSession 开关控制；MQTT 5.0 细化为 Clean Start + Session Expiry Interval。'
          : 'Controlled by CleanSession in MQTT 3.1.1, and refined to Clean Start + Session Expiry Interval in MQTT 5.0.'
      }>
      {/* Left: Clean Session */}
      <GroupZone
        x={28}
        y={86}
        w={468}
        h={356}
        label={isZh ? '临时会话 · Clean Session' : 'Clean Session'}
        badge="Expiry = 0"
        tone="amber"
        dashed
      />
      <NodeCard
        x={58}
        y={130}
        w={408}
        h={56}
        title={isZh ? '1. 已连接（活跃态）' : '1. Connected (Active)'}
        lines={
          isZh
            ? ['持有订阅列表、QoS Inflight 与流量控制窗口']
            : ['Holds active subscriptions, inflight QoS & flow window']
        }
        tone="sky"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={262} y1={186} x2={262} y2={208} tone="amber" />
      <NodeCard
        x={58}
        y={212}
        w={408}
        h={56}
        title={isZh ? '2. 断开连接 / 心跳超时' : '2. Disconnect / Timeout'}
        lines={
          isZh
            ? ['主动发送 DISCONNECT 或 TCP 异常中断']
            : ['Graceful DISCONNECT or unexpected TCP drop']
        }
        tone="amber"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={262} y1={268} x2={262} y2={290} tone="rose" />
      <NodeCard
        x={58}
        y={294}
        w={408}
        h={56}
        title={isZh ? '3. 立即销毁全部会话状态' : '3. State Destroyed Immediately'}
        lines={
          isZh
            ? ['清除全部订阅；离线期间 QoS 1/2 消息直接丢弃']
            : ['All subscriptions removed; offline QoS 1/2 dropped']
        }
        tone="rose"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={262} y1={350} x2={262} y2={372} tone="neutral" dashed />
      <NodeCard
        x={58}
        y={376}
        w={408}
        h={52}
        title={isZh ? '4. 下次重连 = 全新空白会话' : '4. Next Connect = Fresh Session'}
        lines={
          isZh
            ? ['Session Present = 0，必须重新 SUBSCRIBE']
            : ['Session Present = 0; client must re-SUBSCRIBE']
        }
        tone="neutral"
        subtle
        align="left"
        titleSize={11.2}
        lineSize={9.6}
      />

      {/* Center VS Pill */}
      <Pill x={520} y={264} w={38} h={24} label="VS" tone="neutral" fontSize={10} centered />

      {/* Right: Persistent Session */}
      <GroupZone
        x={544}
        y={86}
        w={468}
        h={356}
        label={isZh ? '持久会话 · Persistent Session' : 'Persistent Session'}
        badge="Expiry > 0"
        tone="emerald"
      />
      <NodeCard
        x={574}
        y={130}
        w={408}
        h={56}
        title={isZh ? '1. 已连接（活跃态）' : '1. Connected (Active)'}
        lines={
          isZh
            ? ['持有订阅列表、QoS Inflight 与 Receive Maximum']
            : ['Holds active subscriptions, inflight QoS & Receive Max']
        }
        tone="sky"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={778} y1={186} x2={778} y2={208} tone="amber" />
      <NodeCard
        x={574}
        y={212}
        w={408}
        h={56}
        title={isZh ? '2. 断开连接 · 启动过期计时' : '2. Disconnect · Start Expiry Timer'}
        lines={
          isZh
            ? ['保留会话状态直到 Session Expiry 到期']
            : ['Preserves state until Session Expiry elapses']
        }
        tone="amber"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={778} y1={268} x2={778} y2={290} tone="emerald" />
      <NodeCard
        x={574}
        y={294}
        w={408}
        h={56}
        title={isZh ? '3. 保留订阅并缓冲离线消息' : '3. Keep Subs & Buffer Offline'}
        lines={
          isZh
            ? ['QoS 1/2 写入离线队列（默认上限 1,000 条）']
            : ['QoS 1/2 buffered in offline queue (up to 1,000 msgs)']
        }
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.5}
        lineSize={9.7}
      />
      <Arrow x1={778} y1={350} x2={778} y2={372} tone="emerald" />
      <NodeCard
        x={574}
        y={376}
        w={408}
        h={52}
        title={isZh ? '4. 重连并按序排空离线队列' : '4. Reconnect & Drain Queue'}
        lines={
          isZh
            ? ['Session Present = 1，严格遵守 Receive Maximum 限流']
            : ['Session Present = 1; drains respecting Receive Maximum']
        }
        tone="emerald"
        align="left"
        titleSize={11.2}
        lineSize={9.6}
      />
    </DiagramFrame>
  );
};

const SessionTakeover: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <SequenceDiagram
      title={isZh ? '会话顶号（Takeover）原子流程' : 'Atomic Session Takeover Flow'}
      subtitle={
        isZh
          ? '相同 clientId=sensor-01 重连时，避免双端脑裂与误发遗嘱消息'
          : 'When clientId=sensor-01 reconnects, ownership transfers atomically without duplicate Will'
      }
      legend={[
        {label: isZh ? '数据面' : 'Client', tone: 'emerald'},
        {label: isZh ? '仲裁面' : 'Quorum', tone: 'sky', dashed: true},
      ]}
      actors={[
        {id: 'old', label: isZh ? '旧客户端' : 'Old Client', sublabel: 'sensor-01 (old)', tone: 'amber'},
        {id: 'broker', label: 'JMQX Broker', sublabel: isZh ? '接入节点' : 'Edge Node', tone: 'emerald'},
        {id: 'core', label: 'Core Quorum', sublabel: '7800 / 17800', tone: 'sky'},
        {id: 'new', label: isZh ? '新客户端' : 'New Client', sublabel: 'sensor-01 (new)', tone: 'violet'},
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '新连接携带相同 clientId = sensor-01 发起接入' : 'New connection arrives with same clientId = sensor-01',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'new',
          to: 'broker',
          label: 'CONNECT (clientId=sensor-01)',
          sublabel: isZh ? '携带 Clean Start / Session Expiry' : 'Clean Start / Session Expiry',
          tone: 'violet',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'core',
          label: isZh ? 'CAS 原子接管会话归属权' : 'CAS take over ownership',
          sublabel: isZh ? 'port 7800 → Raft 17800' : 'port 7800 → Raft 17800',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'msg',
          from: 'core',
          to: 'broker',
          label: isZh ? '授权成功（新 epoch 生效）' : 'Ownership granted (new epoch)',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'old',
          label: 'DISCONNECT (0x8E)',
          sublabel: isZh ? 'Session Taken Over 原因码' : 'Reason: Session Taken Over',
          tone: 'rose',
        },
        {
          kind: 'self',
          actor: 'broker',
          label: isZh ? '安全清理旧连接（不误发遗嘱）' : 'Cleanup old socket (no duplicate Will)',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'new',
          label: 'CONNACK (Session Present)',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'new',
          label: isZh ? '按序回放离线 QoS 1/2 队列' : 'Replay offline QoS 1/2 queue',
          sublabel: isZh ? '遵守 Receive Maximum 窗口' : 'Respects Receive Maximum window',
          tone: 'emerald',
        },
        {
          kind: 'note',
          actors: ['old', 'new'],
          label: isZh
            ? '原子 epoch 切换确保全集群仅有一个活跃会话，杜绝重复 Will 告警'
            : 'Atomic epoch fencing guarantees one active session and prevents duplicate LWT alerts',
          tone: 'emerald',
        },
      ]}
      caption={
        isZh
          ? '0x8E 为 MQTT 5.0 标准原因码；MQTT 3.1.1 客户端会直接断开旧 TCP 连接。'
          : '0x8E is the standard MQTT 5.0 reason code; MQTT 3.1.1 clients receive an immediate TCP close.'
      }
    />
  );
};

const TopicWildcards: React.FC<DiagramProps> = ({isZh}) => {
  const rows: {
    filter: string;
    rule: string;
    appMatch: boolean;
    sysMatch: 'yes' | 'no' | 'isolated';
  }[] = [
    {
      filter: 'factory/+/line-1/temp',
      rule: isZh ? '单级通配符 +（匹配任意 1 层）' : 'Single-level + (matches 1 level)',
      appMatch: true,
      sysMatch: 'no',
    },
    {
      filter: 'factory/#',
      rule: isZh ? '多级通配符 #（匹配 0+ 层，仅末尾）' : 'Multi-level # (0+ levels, end only)',
      appMatch: true,
      sysMatch: 'no',
    },
    {
      filter: '#  |  +/+/#',
      rule: isZh ? '根通配符（仅匹配业务主题）' : 'Root wildcard (app topics only)',
      appMatch: true,
      sysMatch: 'isolated',
    },
    {
      filter: '$SYS/#',
      rule: isZh ? '必须显式以 $SYS/ 前缀订阅' : 'Explicit $SYS/ prefix required',
      appMatch: false,
      sysMatch: 'yes',
    },
  ];

  return (
    <DiagramFrame
      height={464}
      title={isZh ? '主题树与通配符匹配规则' : 'Topic Tree & Wildcard Matching'}
      subtitle={
        isZh
          ? '示例主题 factory/shanghai/line-1/temp 与系统命名空间 $SYS/ 的隔离机制'
          : 'Matching rules for factory/shanghai/line-1/temp and strict $SYS/ namespace isolation'
      }
      caption={
        isZh
          ? '通配符 + 与 # 仅用于订阅过滤器，不能出现在 PUBLISH 主题名中；$SYS/ 只能通过显式前缀订阅。'
          : 'Wildcards + and # are valid only in subscription filters, never in PUBLISH topics; $SYS/ requires an explicit prefix.'
      }>
      {/* Top Left: Application Topic Tree */}
      <GroupZone
        x={28}
        y={86}
        w={602}
        h={148}
        label={isZh ? '业务主题树' : 'Application Topic Tree'}
        badge="MATCHABLE BY + / #"
        tone="sky"
      />
      <NodeCard x={44} y={136} w={96} h={42} title="factory" tone="sky" accent="top" titleSize={11.5} />
      <CurvedArrow d="M 140 157 C 162 157, 162 134, 184 134" tone="emerald" />
      <CurvedArrow d="M 140 157 C 162 157, 162 189, 184 189" tone="neutral" dashed />

      <NodeCard x={188} y={114} w={116} h={40} title="shanghai" tone="emerald" accent="left" titleSize={11.2} />
      <Arrow x1={304} y1={134} x2={340} y2={134} tone="emerald" />
      <NodeCard x={344} y={114} w={106} h={40} title="line-1" tone="emerald" accent="left" titleSize={11.2} />
      <Arrow x1={450} y1={134} x2={486} y2={134} tone="emerald" />
      <NodeCard x={490} y={114} w={116} h={40} title="temp" tone="emerald" accent="top" titleSize={11.5} />

      <NodeCard x={188} y={169} w={116} h={40} title="beijing" tone="neutral" subtle titleSize={10.8} />
      <Arrow x1={304} y1={189} x2={340} y2={189} tone="neutral" dashed />
      <NodeCard x={344} y={169} w={106} h={40} title="line-2" tone="neutral" subtle titleSize={10.8} />
      <Arrow x1={450} y1={189} x2={486} y2={189} tone="neutral" dashed />
      <NodeCard x={490} y={169} w={116} h={40} title="humidity" tone="neutral" subtle titleSize={10.8} />

      {/* Top Right: Isolated $SYS Namespace */}
      <GroupZone
        x={652}
        y={86}
        w={360}
        h={148}
        label={isZh ? '系统命名空间（隔离）' : 'System Namespace ($SYS/)'}
        badge={isZh ? '隔离' : 'ISOLATED'}
        tone="rose"
        dashed
      />
      <NodeCard x={672} y={128} w={84} h={40} title="$SYS" tone="rose" accent="top" titleSize={11.5} />
      <Arrow x1={756} y1={148} x2={786} y2={148} tone="rose" />
      <NodeCard
        x={790}
        y={128}
        w={202}
        h={40}
        title="brokers/node-1/clients"
        tone="rose"
        subtle
        titleSize={10.4}
      />
      <Pill
        x={832}
        y={198}
        h={24}
        label={isZh ? '根通配符 # 与 + 永远不会匹配 $SYS/' : 'Root # and + NEVER match $SYS/...'}
        tone="rose"
        fontSize={9.4}
        centered
      />

      {/* Bottom: Matching Table */}
      <GroupZone
        x={28}
        y={254}
        w={984}
        h={186}
        label={isZh ? '通配符匹配对照表' : 'Wildcard Matching Matrix'}
        badge={isZh ? '订阅规则' : 'FILTER RULES'}
        tone="neutral"
      />
      {/* Table Header */}
      <rect x={44} y={292} width={952} height={28} rx={6} fill="var(--diag-card-subtle)" />
      <text x={60} y={310} fontFamily={FONT_SANS} fontSize="10.2" fontWeight="700" fill="var(--diag-text-muted)">
        {isZh ? '订阅过滤器 (Filter)' : 'Subscription Filter'}
      </text>
      <text x={286} y={310} fontFamily={FONT_SANS} fontSize="10.2" fontWeight="700" fill="var(--diag-text-muted)">
        {isZh ? '匹配规则' : 'Rule'}
      </text>
      <text
        x={658}
        y={310}
        fontFamily={FONT_MONO}
        fontSize="9.8"
        fontWeight="700"
        fill="var(--diag-text-muted)"
        textAnchor="middle">
        factory/shanghai/line-1/temp
      </text>
      <text
        x={888}
        y={310}
        fontFamily={FONT_MONO}
        fontSize="9.8"
        fontWeight="700"
        fill="var(--diag-text-muted)"
        textAnchor="middle">
        $SYS/brokers/node-1/clients
      </text>

      {rows.map((row, idx) => {
        const ry = 324 + idx * 27;
        return (
          <g key={row.filter}>
            {idx % 2 === 1 && (
              <rect x={44} y={ry} width={952} height={26} rx={4} fill="var(--diag-card-subtle)" opacity="0.55" />
            )}
            <line
              x1={44}
              y1={ry + 26}
              x2={996}
              y2={ry + 26}
              stroke="var(--diag-divider)"
              strokeWidth="0.8"
            />
            <Pill x={56} y={ry + 4} h={19} label={row.filter} tone="sky" fontSize={9.3} mono />
            <text x={286} y={ry + 17} fontFamily={FONT_SANS} fontSize="10" fill="var(--diag-text)">
              {row.rule}
            </text>
            <Pill
              x={658}
              y={ry + 13}
              w={88}
              h={18}
              label={row.appMatch ? (isZh ? '✓ 匹配' : '✓ MATCH') : isZh ? '✗ 不匹配' : '✗ NO'}
              tone={row.appMatch ? 'emerald' : 'neutral'}
              fontSize={9}
              centered
            />
            <Pill
              x={888}
              y={ry + 13}
              w={96}
              h={18}
              label={
                row.sysMatch === 'yes'
                  ? isZh
                    ? '✓ 匹配'
                    : '✓ MATCH'
                  : row.sysMatch === 'isolated'
                    ? isZh
                      ? '✗ 已隔离'
                      : '✗ ISOLATED'
                    : isZh
                      ? '✗ 不匹配'
                      : '✗ NO'
              }
              tone={row.sysMatch === 'yes' ? 'emerald' : row.sysMatch === 'isolated' ? 'rose' : 'neutral'}
              fontSize={9}
              centered
            />
          </g>
        );
      })}
    </DiagramFrame>
  );
};

const QosComparison: React.FC<DiagramProps> = ({isZh}) => {
  const uid = useDiagramUid();
  const cards = [
    {
      x: 28,
      tone: 'sky' as const,
      badge: 'QoS 0',
      title: isZh ? '最多一次 · At most once' : 'At Most Once',
      analogy: isZh ? '生活类比：普通平信' : 'Analogy: Regular mail',
      steps: ['PUBLISH'],
      stepNote: isZh ? '发完即忘，无 ACK 确认' : 'Fire & forget, no ACK',
      rows: isZh
        ? [
            ['握手报文', '1 步（PUBLISH）'],
            ['重传机制', '无重传'],
            ['投递保证', '可能丢失 · 不重复'],
            ['典型场景', '周期温湿度、GPS 轨迹'],
          ]
        : [
            ['Handshake', '1 step (PUBLISH only)'],
            ['Retry', 'None (fire & forget)'],
            ['Guarantee', 'May drop · No dup'],
            ['Best for', 'Periodic temp, GPS ticks'],
          ],
      footer: isZh ? '最快 · 最低开销' : 'Fastest · Lowest overhead',
    },
    {
      x: 366,
      tone: 'emerald' as const,
      badge: 'QoS 1',
      title: isZh ? '至少一次 · At least once' : 'At Least Once',
      analogy: isZh ? '生活类比：挂号信' : 'Analogy: Registered mail',
      steps: ['PUBLISH', 'PUBACK'],
      stepNote: isZh ? '收到回执前按时间轮重试' : 'Timer-wheel retry until ACK',
      rows: isZh
        ? [
            ['握手报文', '2 步（PUBLISH → PUBACK）'],
            ['重传机制', '5s × 3 次'],
            ['投递保证', '不丢失 · 可能重复'],
            ['典型场景', '设备告警、状态上报'],
          ]
        : [
            ['Handshake', '2 steps (PUBLISH → PUBACK)'],
            ['Retry', '5s × 3 (timer wheel)'],
            ['Guarantee', 'No loss · May duplicate'],
            ['Best for', 'Alerts, state telemetry'],
          ],
      footer: isZh ? '均衡 · 业务默认首选' : 'Balanced · Default choice',
    },
    {
      x: 704,
      tone: 'violet' as const,
      badge: 'QoS 2',
      title: isZh ? '恰好一次 · Exactly once' : 'Exactly Once',
      analogy: isZh ? '生活类比：双重签收' : 'Analogy: Signed receipt',
      steps: ['PUB', 'PUBREC', 'PUBREL', 'COMP'],
      stepNote: isZh ? '四步握手精确去重' : '4-step handshake deduplicates',
      rows: isZh
        ? [
            ['握手报文', '4 步双向确认'],
            ['重传机制', '5s × 5 次'],
            ['投递保证', '不丢失 · 不重复'],
            ['典型场景', '计费计量、关键控制指令'],
          ]
        : [
            ['Handshake', '4 steps (two-phase)'],
            ['Retry', '5s × 5 (dedup state)'],
            ['Guarantee', 'No loss · No duplicates'],
            ['Best for', 'Billing, critical commands'],
          ],
      footer: isZh ? '最严苛 · 4× 往返开销' : 'Strictest · Highest RTT cost',
    },
  ];

  return (
    <DiagramFrame
      height={458}
      title={isZh ? 'MQTT QoS 0 / 1 / 2 等级对比' : 'MQTT QoS 0 / 1 / 2 Comparison'}
      subtitle={
        isZh
          ? '用日常寄信类比理解可靠性、重传策略与开销的权衡'
          : 'Everyday mail analogies illustrating reliability, retry budgets, and overhead trade-offs'
      }
      caption={
        isZh
          ? '实际端到端 QoS 取发布端与订阅端授权等级的最小值（min(pubQoS, subQoS)）。'
          : 'Effective delivery QoS between publisher and subscriber is always min(pubQoS, subQoS).'
      }>
      {cards.map((card) => {
        const c = TONE_COLOR[card.tone];
        const w = 308;
        const y = 88;
        const h = 342;
        return (
          <g key={card.badge}>
            <rect
              x={card.x}
              y={y}
              width={w}
              height={h}
              rx="14"
              fill="var(--diag-card)"
              stroke={c.main}
              strokeOpacity="0.6"
              strokeWidth="1.4"
              filter={`url(#sh-${uid})`}
            />
            <rect x={card.x + 20} y={y} width={w - 40} height="4" rx="2" fill={c.main} />
            <Pill x={card.x + 20} y={y + 18} w={58} h={20} label={card.badge} tone={card.tone} fontSize={10} />
            <text
              x={card.x + 88}
              y={y + 32}
              fontFamily={FONT_SANS}
              fontSize="13.2"
              fontWeight="700"
              fill="var(--diag-text)">
              {card.title}
            </text>
            <Pill
              x={card.x + w / 2}
              y={y + 62}
              w={w - 40}
              h={24}
              label={card.analogy}
              tone={card.tone}
              fontSize={9.8}
              centered
            />

            {/* Mini Handshake Box */}
            <rect
              x={card.x + 18}
              y={y + 88}
              width={w - 36}
              height={68}
              rx="10"
              fill="var(--diag-card-subtle)"
              stroke="var(--diag-divider)"
              strokeWidth="1"
            />
            {card.steps.length === 1 && (
              <g>
                <text x={card.x + 34} y={y + 116} fontFamily={FONT_SANS} fontSize="9.5" fontWeight="600" fill="var(--diag-text-muted)">
                  Pub
                </text>
                <Arrow x1={card.x + 62} y1={y + 113} x2={card.x + w - 76} y2={y + 113} tone={card.tone} label="PUBLISH" />
                <text x={card.x + w - 34} y={y + 116} fontFamily={FONT_SANS} fontSize="9.5" fontWeight="600" fill="var(--diag-text-muted)" textAnchor="end">
                  Broker
                </text>
              </g>
            )}
            {card.steps.length === 2 && (
              <g>
                <Arrow x1={card.x + 56} y1={y + 106} x2={card.x + w - 56} y2={y + 106} tone={card.tone} label="PUBLISH" />
                <Arrow x1={card.x + w - 56} y1={y + 128} x2={card.x + 56} y2={y + 128} tone={card.tone} dashed label="PUBACK" />
              </g>
            )}
            {card.steps.length === 4 && (
              <g>
                {card.steps.map((st, idx) => {
                  const px = card.x + 30 + idx * 64;
                  return (
                    <g key={st}>
                      <Pill x={px} y={y + 106} w={54} h={19} label={st} tone={card.tone} fontSize={8.2} mono />
                      {idx < 3 && (
                        <line
                          x1={px + 54}
                          y1={y + 115.5}
                          x2={px + 64}
                          y2={y + 115.5}
                          stroke={c.main}
                          strokeWidth="1.6"
                        />
                      )}
                    </g>
                  );
                })}
              </g>
            )}
            <text
              x={card.x + w / 2}
              y={y + 148}
              fontFamily={FONT_SANS}
              fontSize="9.2"
              fill="var(--diag-text-subtle)"
              textAnchor="middle">
              {card.stepNote}
            </text>

            {/* Spec Rows */}
            {card.rows.map(([k, v], i) => {
              const ry = y + 180 + i * 29;
              return (
                <g key={k}>
                  <circle cx={card.x + 26} cy={ry - 3} r="2.8" fill={c.main} />
                  <text x={card.x + 36} y={ry} fontFamily={FONT_SANS} fontSize="10" fontWeight="700" fill="var(--diag-text-muted)">
                    {k}
                  </text>
                  <text
                    x={card.x + w - 20}
                    y={ry}
                    fontFamily={FONT_SANS}
                    fontSize="10"
                    fontWeight="600"
                    fill="var(--diag-text)"
                    textAnchor="end">
                    {v}
                  </text>
                  {i < card.rows.length - 1 && (
                    <line
                      x1={card.x + 22}
                      y1={ry + 11}
                      x2={card.x + w - 22}
                      y2={ry + 11}
                      stroke="var(--diag-divider)"
                      strokeWidth="0.8"
                    />
                  )}
                </g>
              );
            })}

            {/* Bottom Summary Bar */}
            <rect
              x={card.x + 18}
              y={y + h - 42}
              width={w - 36}
              height={26}
              rx="8"
              fill={c.soft}
              stroke={c.main}
              strokeOpacity="0.45"
              strokeWidth="1"
            />
            <text
              x={card.x + w / 2}
              y={y + h - 25}
              fontFamily={FONT_SANS}
              fontSize="9.8"
              fontWeight="700"
              fill={c.text}
              textAnchor="middle">
              {card.footer}
            </text>
          </g>
        );
      })}
    </DiagramFrame>
  );
};

const Qos1Sequence: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <SequenceDiagram
      title={isZh ? 'QoS 1 至少一次投递与重试时序' : 'QoS 1 At-Least-Once Sequence'}
      subtitle={
        isZh
          ? '出站持久化 + 时间轮重试（5s × 3），ACK 后清理或超限记入 abandoned 指标'
          : 'Outbound persistence with timer-wheel retries (5s × 3), ACK cleanup, and abandoned metric'
      }
      actors={[
        {id: 'pub', label: isZh ? '发布端' : 'Publisher', sublabel: 'Client A', tone: 'sky'},
        {id: 'broker', label: 'JMQX Broker', sublabel: isZh ? '路由 + 时间轮' : 'Router + Timer Wheel', tone: 'emerald'},
        {id: 'sub', label: isZh ? '订阅端' : 'Subscriber', sublabel: 'Client B', tone: 'violet'},
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '入站段 · Publisher → Broker' : 'Inbound Leg · Publisher → Broker',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'pub',
          to: 'broker',
          label: 'PUBLISH (QoS 1, packetId=10)',
          tone: 'sky',
        },
        {
          kind: 'self',
          actor: 'broker',
          label: isZh ? '路由匹配并持久化出站消息' : 'Route & persist outbound QoS 1',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'pub',
          label: 'PUBACK (packetId=10)',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh ? '出站段 · Broker → Subscriber（时间轮重试）' : 'Outbound Leg · Broker → Subscriber (Retry)',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'sub',
          label: 'PUBLISH (QoS 1, packetId=42)',
          tone: 'emerald',
        },
        {
          kind: 'note',
          actors: ['broker', 'sub'],
          label: isZh ? '5s 未收到 PUBACK → 置 DUP=1 重试，最多 3 次' : 'No PUBACK in 5s → resend with DUP=1, up to 3 retries',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'sub',
          to: 'broker',
          label: 'PUBACK (packetId=42)',
          tone: 'emerald',
          dashed: true,
        },
        {
          kind: 'self',
          actor: 'broker',
          label: isZh ? '清理 inflight 与定时器' : 'Clear inflight state & timer',
          tone: 'emerald',
        },
        {
          kind: 'note',
          actors: ['broker', 'sub'],
          label: isZh
            ? '若 3 次重试仍超时 → 移除 inflight 并递增 abandoned 监控指标'
            : 'After 3 failed retries → drop inflight & increment abandoned metric',
          tone: 'rose',
        },
      ]}
      caption={
        isZh
          ? '若 PUBACK 在网络中丢失，重试会导致订阅端收到重复消息，业务消费端需保持幂等。'
          : 'If a PUBACK is lost in transit, retries deliver a duplicate message — keep subscribers idempotent.'
      }
    />
  );
};

const Qos2Sequence: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <SequenceDiagram
      title={isZh ? 'QoS 2 恰好一次四步握手时序' : 'QoS 2 Exactly-Once 4-Step Sequence'}
      subtitle={
        isZh
          ? '入站与出站各自完成 PUBLISH → PUBREC → PUBREL → PUBCOMP 精确去重'
          : 'Independent inbound and outbound 4-step handshakes with 0x92 unknown packetId protection'
      }
      actors={[
        {id: 'pub', label: isZh ? '发布端' : 'Publisher', sublabel: 'Client A', tone: 'sky'},
        {id: 'broker', label: 'JMQX Broker', sublabel: isZh ? '去重状态机' : 'Dedup State Machine', tone: 'emerald'},
        {id: 'sub', label: isZh ? '订阅端' : 'Subscriber', sublabel: 'Client B', tone: 'violet'},
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '入站四步握手 · Publisher → Broker' : 'Inbound 4-Step · Publisher → Broker',
          tone: 'sky',
        },
        {kind: 'msg', from: 'pub', to: 'broker', label: 'PUBLISH (QoS 2, id=7)', tone: 'sky'},
        {
          kind: 'msg',
          from: 'broker',
          to: 'pub',
          label: 'PUBREC (id=7)',
          sublabel: isZh ? '记录 id=7 防止重复投递' : 'Record id=7 to prevent duplicates',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'msg',
          from: 'pub',
          to: 'broker',
          label: 'PUBREL (id=7)',
          sublabel: isZh ? '未知 packetId 返回 0x92' : 'Unknown packetId → reason 0x92',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'pub',
          label: 'PUBCOMP (id=7)',
          sublabel: isZh ? '释放 id=7，入站完成' : 'Release id=7 & complete inbound',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh ? '出站四步握手 · Broker → Subscriber' : 'Outbound 4-Step · Broker → Subscriber',
          tone: 'violet',
        },
        {kind: 'msg', from: 'broker', to: 'sub', label: 'PUBLISH (QoS 2, id=21)', tone: 'violet'},
        {kind: 'msg', from: 'sub', to: 'broker', label: 'PUBREC (id=21)', tone: 'violet', dashed: true},
        {
          kind: 'msg',
          from: 'broker',
          to: 'sub',
          label: 'PUBREL (id=21)',
          sublabel: isZh ? '未收到确认时按 5s × 5 次重试' : 'Retry 5s × 5 until confirmed',
          tone: 'amber',
        },
        {kind: 'msg', from: 'sub', to: 'broker', label: 'PUBCOMP (id=21)', tone: 'violet', dashed: true},
        {
          kind: 'note',
          actors: ['pub', 'sub'],
          label: isZh
            ? 'MQTT 5.0 原因码 0x92（Packet Identifier Not Found）用于安全拒收孤立的 PUBREL 重试'
            : 'MQTT 5.0 reason 0x92 (Packet Identifier Not Found) safely handles orphaned PUBREL retries',
          tone: 'neutral',
        },
      ]}
      caption={
        isZh
          ? 'Broker 在入站阶段仅投递一次给订阅路由，与出站阶段解耦以保证端到端恰好一次。'
          : 'The broker decouples inbound and outbound handshakes so each side guarantees exactly-once delivery independently.'
      }
    />
  );
};

const ReqRespSequence: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <SequenceDiagram
      title={isZh ? 'MQTT 5.0 请求-响应模式时序' : 'MQTT 5.0 Request-Response Pattern'}
      subtitle={
        isZh
          ? '利用 Response Topic 与 Correlation Data 在异步 pub/sub 上实现 RPC 关联'
          : 'Using Response Topic and Correlation Data to correlate replies over pub/sub'
      }
      actors={[
        {id: 'req', label: isZh ? '请求方' : 'Requester', sublabel: isZh ? 'App / 控制台' : 'App / Console', tone: 'sky'},
        {id: 'broker', label: 'JMQX Broker', sublabel: isZh ? '透传属性' : 'Preserves Props', tone: 'emerald'},
        {id: 'rsp', label: isZh ? '响应方' : 'Responder', sublabel: isZh ? '门锁设备' : 'Door Lock Device', tone: 'violet'},
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '1. 提前订阅私有回复主题' : '1. Subscribe to Private Reply Channel',
          tone: 'sky',
        },
        {kind: 'msg', from: 'req', to: 'broker', label: 'SUBSCRIBE reply/req-01', tone: 'sky'},
        {kind: 'msg', from: 'broker', to: 'req', label: 'SUBACK (granted)', tone: 'sky', dashed: true},
        {
          kind: 'divider',
          label: isZh ? '2. 携带 MQTT 5.0 属性发送指令' : '2. Publish Command with MQTT 5.0 Properties',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'req',
          to: 'broker',
          label: 'PUBLISH cmd/door/lock',
          sublabel: 'Response Topic: reply/req-01  ·  Correlation Data: 0xA1B2',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'rsp',
          label: 'PUBLISH cmd/door/lock',
          sublabel: isZh ? '完整透传 Response Topic 与 Correlation Data' : 'Forwards both properties intact',
          tone: 'emerald',
        },
        {
          kind: 'note',
          actors: ['broker', 'rsp'],
          label: isZh ? '响应方执行开锁动作并提取 Correlation Data (0xA1B2)' : 'Responder executes command & reads Correlation Data (0xA1B2)',
          tone: 'amber',
        },
        {
          kind: 'divider',
          label: isZh ? '3. 回发响应并关联请求' : '3. Reply & Correlate',
          tone: 'violet',
        },
        {
          kind: 'msg',
          from: 'rsp',
          to: 'broker',
          label: 'PUBLISH reply/req-01',
          sublabel: 'Correlation Data: 0xA1B2  ·  Payload: {"ok":true}',
          tone: 'violet',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'req',
          label: 'PUBLISH reply/req-01',
          sublabel: isZh ? '按 0xA1B2 精确匹配待处理请求' : 'Matched to pending request 0xA1B2',
          tone: 'violet',
        },
      ]}
      caption={
        isZh
          ? 'Broker 不解析 Correlation Data 内容，只负责无损透传，因此天然支持并发请求乱序回复。'
          : 'The broker treats Correlation Data as opaque bytes, enabling concurrent requests with out-of-order replies.'
      }
    />
  );
};

const ClusterArchitecture: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <DiagramFrame
      height={552}
      title={isZh ? 'JMQX Core + Replicant 分层集群架构' : 'JMQX Core + Replicant Cluster Architecture'}
      subtitle={
        isZh
          ? '控制面（Multi-Raft 仲裁）与数据面（边缘直连转发网格）彻底解耦'
          : 'Clean separation between Control Plane (Multi-Raft quorum) and Data Plane (direct peer mesh)'
      }
      legend={[
        {label: isZh ? '数据面' : 'Data Plane', tone: 'emerald'},
        {label: isZh ? '控制面' : 'Control Plane', tone: 'sky', dashed: true},
      ]}
      caption={
        isZh
          ? '扩展 Replicant 即可线性增加连接与吞吐能力；Core 维持 3 或 5 节点即可提供高可用元数据仲裁。'
          : 'Scale Replicants horizontally for connections and throughput; keep 3 or 5 Core nodes for resilient consensus.'
      }>
      {/* Top Row: Devices, L4 LB, Backend Apps */}
      <NodeCard
        x={28}
        y={84}
        w={210}
        h={62}
        title={isZh ? 'IoT 设备群' : 'IoT Devices'}
        lines={[isZh ? '传感器 / 网关 / 车机' : 'Sensors · Gateways']}
        tone="neutral"
        titleSize={11.5}
        lineSize={9.4}
      />
      <Arrow x1={238} y1={115} x2={302} y2={115} tone="emerald" label="MQTT" />

      <NodeCard
        x={306}
        y={84}
        w={428}
        h={62}
        badge="1883 · 8883 · 8083 · 8084"
        title={isZh ? 'L4 负载均衡器' : 'L4 Load Balancer'}
        tone="emerald"
        accent="top"
        titleSize={12}
      />

      <Arrow x1={798} y1={115} x2={738} y2={115} tone="emerald" label="PUB/SUB" />
      <NodeCard
        x={802}
        y={84}
        w={210}
        h={62}
        title={isZh ? '业务后端应用' : 'Backend Apps'}
        lines={[isZh ? '规则消费 / 控制服务' : 'Consumers · Control APIs']}
        tone="neutral"
        titleSize={11.5}
        lineSize={9.4}
      />

      {/* Fan-out from L4 LB to Replicant Edge Layer (clean vertical entry, zero label crossing) */}
      <Arrow x1={400} y1={146} x2={400} y2={182} tone="emerald" />
      <Arrow x1={520} y1={146} x2={520} y2={182} tone="emerald" />
      <Arrow x1={640} y1={146} x2={640} y2={182} tone="emerald" />

      {/* Middle Zone: Replicant Edge Layer */}
      <GroupZone
        x={28}
        y={182}
        w={984}
        h={178}
        label={isZh ? 'Replicant 边缘接入层 × N（数据面）' : 'Replicant Edge Layer × N (Data Plane)'}
        badge={isZh ? '本地路由副本' : 'LOCAL ROUTE COPY'}
        tone="emerald"
      />

      <NodeCard
        x={56}
        y={220}
        w={252}
        h={90}
        badge="REPLICANT-1"
        title={isZh ? '边缘节点 1' : 'Edge Node 1'}
        lines={
          isZh
            ? ['MQTT 接入 · 本地路由查表', '每对节点 4 stripes 复用通道']
            : ['MQTT ingress · local route copy', '4 stripes/peer forward pool']
        }
        tone="emerald"
        accent="top"
        titleSize={11.6}
        lineSize={9.6}
      />
      <NodeCard
        x={394}
        y={220}
        w={252}
        h={90}
        badge="REPLICANT-2"
        title={isZh ? '边缘节点 2' : 'Edge Node 2'}
        lines={
          isZh
            ? ['MQTT 接入 · 本地路由查表', '每对节点 4 stripes 复用通道']
            : ['MQTT ingress · local route copy', '4 stripes/peer forward pool']
        }
        tone="emerald"
        accent="top"
        titleSize={11.6}
        lineSize={9.6}
      />
      <NodeCard
        x={732}
        y={220}
        w={252}
        h={90}
        badge="REPLICANT-3"
        title={isZh ? '边缘节点 3' : 'Edge Node 3'}
        lines={
          isZh
            ? ['MQTT 接入 · 本地路由查表', '每对节点 4 stripes 复用通道']
            : ['MQTT ingress · local route copy', '4 stripes/peer forward pool']
        }
        tone="emerald"
        accent="top"
        titleSize={11.6}
        lineSize={9.6}
      />

      {/* Peer-to-peer direct forward mesh on 7900 */}
      <Arrow x1={308} y1={265} x2={394} y2={265} tone="emerald" both label="7900" />
      <Arrow x1={646} y1={265} x2={732} y2={265} tone="emerald" both label="7900" />
      <CurvedArrow
        d="M 182 310 C 182 344, 858 344, 858 310"
        tone="emerald"
        both
        label={isZh ? '点对点直连转发网格 · port 7900（不经过 Core）' : 'Direct Peer Forward Mesh · port 7900 (no Core hop)'}
        labelX={520}
        labelY={336}
      />

      {/* Control Plane sync links (7800) */}
      <Arrow x1={182} y1={360} x2={182} y2={406} tone="sky" dashed both label="7800" />
      <Arrow x1={520} y1={360} x2={520} y2={406} tone="sky" dashed both label="7800" />
      <Arrow x1={858} y1={360} x2={858} y2={406} tone="sky" dashed both label="7800" />

      {/* Bottom Zone: Core Quorum */}
      <GroupZone
        x={28}
        y={406}
        w={984}
        h={126}
        label={isZh ? 'Core 仲裁层 × 3 或 5（控制面）' : 'Core Quorum × 3 or 5 (Control Plane)'}
        badge={isZh ? 'Multi-Raft 共识' : 'MULTI-RAFT'}
        tone="sky"
        dashed
      />

      <NodeCard
        x={56}
        y={438}
        w={252}
        h={78}
        badge="LEADER"
        title="Core-1"
        lines={[isZh ? 'Raft 写入 · 元数据分发 (7800)' : 'Raft writes · metadata push (7800)']}
        tone="sky"
        accent="top"
        titleSize={11.8}
        lineSize={9.6}
      />
      <NodeCard
        x={394}
        y={438}
        w={252}
        h={78}
        badge="FOLLOWER"
        title="Core-2"
        lines={[isZh ? '日志复制与多数派投票' : 'Log replication & quorum vote']}
        tone="sky"
        subtle
        titleSize={11.8}
        lineSize={9.6}
      />
      <NodeCard
        x={732}
        y={438}
        w={252}
        h={78}
        badge="FOLLOWER"
        title="Core-3"
        lines={[isZh ? '日志复制与多数派投票' : 'Log replication & quorum vote']}
        tone="sky"
        subtle
        titleSize={11.8}
        lineSize={9.6}
      />

      <Arrow x1={308} y1={477} x2={394} y2={477} tone="sky" dashed both label="17800" />
      <Arrow x1={646} y1={477} x2={732} y2={477} tone="sky" dashed both label="17800" />
    </DiagramFrame>
  );
};

const ClusterCrossNodeFlow: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <SequenceDiagram
      title={isZh ? '跨节点消息路由与直连转发时序' : 'Cross-Node Routing & Direct Forward Flow'}
      subtitle={
        isZh
          ? '订阅路由经 Core 仲裁同步，业务发布查本地副本后经 7900 端口直连转发'
          : 'Routes sync via Core quorum; published messages forward directly via port 7900 with zero Core hop'
      }
      legend={[
        {label: isZh ? '数据面' : 'Data Plane', tone: 'emerald'},
        {label: isZh ? '控制面' : 'Control Plane', tone: 'sky', dashed: true},
      ]}
      actors={[
        {id: 'devA', label: isZh ? '设备 A' : 'Device A', sublabel: isZh ? '发布端' : 'Publisher', tone: 'neutral'},
        {id: 'r1', label: 'Replicant-1', sublabel: isZh ? '边缘节点 1' : 'Edge Node 1', tone: 'emerald'},
        {id: 'core', label: 'Core Cluster', sublabel: '7800 / 17800', tone: 'sky'},
        {id: 'r2', label: 'Replicant-2', sublabel: isZh ? '边缘节点 2' : 'Edge Node 2', tone: 'emerald'},
        {id: 'devB', label: isZh ? '设备 B' : 'Device B', sublabel: isZh ? '订阅端' : 'Subscriber', tone: 'neutral'},
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '控制面 · 订阅路由注册与全网同步' : 'Control Plane · Route Registration & Sync',
          tone: 'sky',
        },
        {kind: 'msg', from: 'devB', to: 'r2', label: 'SUBSCRIBE factory/temp', tone: 'emerald'},
        {
          kind: 'msg',
          from: 'r2',
          to: 'core',
          label: isZh ? '上报订阅路由 (port 7800)' : 'Report route (port 7800)',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'self',
          actor: 'core',
          label: isZh ? 'Multi-Raft 复制 (17800)' : 'Raft replicate (17800)',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'core',
          to: 'r1',
          label: isZh ? '推送路由增量 (port 7800)' : 'Push route delta (port 7800)',
          tone: 'sky',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh ? '数据面 · 零 Core 跳数直连转发' : 'Data Plane · Zero-Core-Hop Direct Forward',
          tone: 'emerald',
        },
        {kind: 'msg', from: 'devA', to: 'r1', label: 'PUBLISH factory/temp', tone: 'emerald'},
        {
          kind: 'self',
          actor: 'r1',
          label: isZh ? '命中本地副本（不经过 Core）' : 'Local route hit (no Core hop!)',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'r1',
          to: 'r2',
          label: isZh ? '直连转发 (port 7900)' : 'Direct forward (port 7900)',
          sublabel: isZh ? '4 stripes/peer 低延迟复用连接' : '4 stripes/peer low-latency mesh',
          tone: 'emerald',
        },
        {kind: 'msg', from: 'r2', to: 'devB', label: isZh ? '投递 PUBLISH' : 'Deliver PUBLISH', tone: 'emerald'},
      ]}
      caption={
        isZh
          ? 'Core 只参与路由变更等低频控制操作；高频 MQTT 消息永远在 Replicant 之间直连传输。'
          : 'Core handles infrequent control updates only; high-frequency MQTT payloads travel directly between Replicants.'
      }
    />
  );
};

const ClusterRaftFailover: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <DiagramFrame
      height={464}
      title={isZh ? 'Multi-Raft 多数派选主与无感容灾' : 'Multi-Raft Quorum & Failover'}
      subtitle={
        isZh
          ? '单台 Core 故障后 ~1s 内自动选出新 Leader，期间 Replicant 数据面转发零中断'
          : 'A 3-Core cluster elects a new Leader in ~1s while Replicants forward MQTT traffic uninterrupted'
      }
      caption={
        isZh
          ? '生产环境推荐部署 3 或 5 个 Core 节点（奇数节点满足 majority = ⌊N/2⌋ + 1），切勿部署 2 节点集群。'
          : 'Deploy 3 or 5 Core nodes in production (majority = ⌊N/2⌋ + 1). Never run a 2-node Core cluster.'
      }>
      {/* Left Main Zone */}
      <GroupZone
        x={28}
        y={86}
        w={654}
        h={352}
        label={isZh ? '3-Core 故障切换与数据面存活视图' : '3-Core Failover & Live Data Plane'}
        badge="electionTimeoutMs: 1000ms"
        tone="neutral"
      />

      {/* Crashed Core-1 */}
      <NodeCard
        x={48}
        y={136}
        w={172}
        h={98}
        badge={isZh ? '宕机 · OFFLINE' : 'CRASHED'}
        title="Core-1"
        lines={isZh ? ['原 Leader 节点失联', '无法参与投票与写入'] : ['Former Leader down', 'Excluded from quorum']}
        tone="rose"
        accent="top"
        titleSize={12}
        lineSize={9.6}
      />

      {/* Surviving Quorum Highlight */}
      <GroupZone
        x={244}
        y={118}
        w={420}
        h={132}
        label={isZh ? '存活多数派（2 / 3 Majority）' : 'Healthy Quorum (2 / 3 Majority)'}
        badge={isZh ? '~1s 完成选主' : '~1s ELECTION'}
        tone="emerald"
        dashed
      />
      <NodeCard
        x={260}
        y={152}
        w={168}
        h={82}
        badge="NEW LEADER"
        title="Core-2"
        lines={[isZh ? '承接写请求与同步' : 'Serves writes & sync']}
        tone="emerald"
        accent="top"
        titleSize={11.8}
        lineSize={9.5}
      />
      <Arrow x1={428} y1={193} x2={480} y2={193} tone="emerald" both label="17800" />
      <NodeCard
        x={480}
        y={152}
        w={168}
        h={82}
        badge="FOLLOWER"
        title="Core-3"
        lines={[isZh ? '投票确认并复制日志' : 'Votes & replicates log']}
        tone="emerald"
        accent="top"
        titleSize={11.8}
        lineSize={9.5}
      />

      {/* Sync Arrow down to Replicant */}
      <Arrow
        x1={344}
        y1={250}
        x2={344}
        y2={290}
        tone="sky"
        dashed
        label={isZh ? '新 Leader 恢复 7800 同步' : 'Resume 7800 sync'}
        labelOffsetX={98}
      />

      {/* Replicant Data Plane Uninterrupted */}
      <GroupZone
        x={48}
        y={294}
        w={616}
        h={124}
        label={isZh ? 'Replicant 边缘层（业务转发零中断）' : 'Replicant Edge Layer (Zero Downtime)'}
        badge={isZh ? '本地路由继续工作' : 'LIVE TRAFFIC'}
        tone="emerald"
      />
      <NodeCard x={68} y={334} w={148} h={64} title="Replicant-1" lines={[isZh ? 'MQTT 在线' : 'MQTT live']} tone="emerald" accent="left" titleSize={11.3} lineSize={9.4} />
      <Arrow x1={216} y1={366} x2={282} y2={366} tone="emerald" both label="7900" />
      <NodeCard x={282} y={334} w={148} h={64} title="Replicant-2" lines={[isZh ? 'MQTT 在线' : 'MQTT live']} tone="emerald" accent="left" titleSize={11.3} lineSize={9.4} />
      <Arrow x1={430} y1={366} x2={496} y2={366} tone="emerald" both label="7900" />
      <NodeCard x={496} y={334} w={148} h={64} title="Replicant-3" lines={[isZh ? 'MQTT 在线' : 'MQTT live']} tone="emerald" accent="left" titleSize={11.3} lineSize={9.4} />

      {/* Right Side Callout: Quorum Math */}
      <GroupZone
        x={704}
        y={86}
        w={308}
        h={352}
        label={isZh ? 'Quorum 容错速查' : 'Quorum Math Guide'}
        badge="⌊N/2⌋ + 1"
        tone="sky"
      />
      <NodeCard
        x={724}
        y={130}
        w={268}
        h={82}
        badge={isZh ? '避免使用' : 'AVOID'}
        title={isZh ? '2 Core 节点（多数派 2/2）' : '2 Core Nodes (Majority 2/2)'}
        lines={[isZh ? '容忍 0 故障：任一节点宕机即不可写' : '0 faults tolerated · any crash halts writes']}
        tone="rose"
        accent="left"
        align="left"
        titleSize={11.2}
        lineSize={9.3}
      />
      <NodeCard
        x={724}
        y={226}
        w={268}
        h={82}
        badge={isZh ? '生产推荐' : 'RECOMMENDED'}
        title={isZh ? '3 Core 节点（多数派 2/3）' : '3 Core Nodes (Majority 2/3)'}
        lines={[isZh ? '容忍 1 故障：兼顾高可用与低成本' : '1 fault tolerated · standard HA baseline']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={11.2}
        lineSize={9.3}
      />
      <NodeCard
        x={724}
        y={322}
        w={268}
        h={82}
        badge={isZh ? '多可用区' : 'HIGH HA'}
        title={isZh ? '5 Core 节点（多数派 3/5）' : '5 Core Nodes (Majority 3/5)'}
        lines={[isZh ? '容忍 2 故障：适合关键多 AZ 生产' : '2 faults tolerated · multi-AZ critical']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={11.2}
        lineSize={9.3}
      />
      <text
        x={858}
        y={424}
        fontFamily={FONT_SANS}
        fontSize="9.6"
        fontWeight="600"
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        {isZh ? '选主期间已建立连接与本地路由持续服务' : 'Existing connections & local routes keep serving'}
      </text>
    </DiagramFrame>
  );
};

const ClusterReplicantSync: React.FC<DiagramProps> = ({isZh}) => {
  return (
    <DiagramFrame
      height={462}
      title={isZh ? 'Replicant 心跳租约与断线恢复机制' : 'Replicant Heartbeat Lease & Recovery'}
      subtitle={
        isZh
          ? '宽限期吸收 GC 停顿；按中断时长自动选择增量回放或全量快照同步'
          : 'Grace window absorbs GC pauses; recovery chooses incremental delta replay or full snapshot sync'
      }
      caption={
        isZh
          ? '重放缓冲上限 200,000 条路由事件，覆盖绝大多数网络抖动与节点滚动重启场景。'
          : 'The 200k-event replay buffer covers transient network blips and rolling restarts without full snapshot cost.'
      }>
      {/* Top Timeline Zone */}
      <GroupZone
        x={28}
        y={86}
        w={984}
        h={168}
        label={isZh ? '心跳、租约与路由清理时间轴' : 'Heartbeat, Lease & Route Cleanup Timeline'}
        badge="5s → 15s → +15s"
        tone="amber"
      />

      {/* Timeline Segments */}
      <rect x={68} y={146} width={250} height={24} rx={12} fill={TONE_COLOR.emerald.soft} stroke={TONE_COLOR.emerald.main} strokeWidth="1.4" />
      <rect x={324} y={146} width={310} height={24} rx={12} fill={TONE_COLOR.amber.soft} stroke={TONE_COLOR.amber.main} strokeWidth="1.4" />
      <rect x={640} y={146} width={332} height={24} rx={12} fill={TONE_COLOR.violet.soft} stroke={TONE_COLOR.violet.main} strokeWidth="1.4" />

      {/* Tick labels above */}
      <text x={68} y={134} fontFamily={FONT_MONO} fontSize="10" fontWeight="700" fill="var(--diag-text-muted)">t = 0s</text>
      <text x={321} y={134} fontFamily={FONT_MONO} fontSize="10" fontWeight="700" fill="var(--diag-emerald-text)" textAnchor="middle">t = 5s</text>
      <text x={637} y={134} fontFamily={FONT_MONO} fontSize="10" fontWeight="700" fill="var(--diag-amber-text)" textAnchor="middle">t = 15s</text>
      <text x={972} y={134} fontFamily={FONT_MONO} fontSize="10" fontWeight="700" fill="var(--diag-violet-text)" textAnchor="end">t = 30s</text>

      {/* Labels inside bars */}
      <text x={193} y={162} fontFamily={FONT_SANS} fontSize="10.2" fontWeight="700" fill={TONE_COLOR.emerald.text} textAnchor="middle">
        {isZh ? '心跳周期 · 5s' : 'Heartbeat · 5s'}
      </text>
      <text x={479} y={162} fontFamily={FONT_SANS} fontSize="10.2" fontWeight="700" fill={TONE_COLOR.amber.text} textAnchor="middle">
        {isZh ? '租约 TTL · 15s' : 'Lease TTL · 15s'}
      </text>
      <text x={806} y={162} fontFamily={FONT_SANS} fontSize="10.2" fontWeight="700" fill={TONE_COLOR.violet.text} textAnchor="middle">
        {isZh ? '路由清理延迟 · +15s' : 'Route Cleanup Delay · +15s'}
      </text>

      {/* Explanations below bars */}
      <NodeCard
        x={68}
        y={184}
        w={250}
        h={54}
        title={isZh ? '健康续约' : 'Healthy Renewal'}
        lines={[isZh ? '定期向 Core 发送租约心跳' : 'Periodic lease heartbeat to Core']}
        tone="emerald"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />
      <NodeCard
        x={324}
        y={184}
        w={310}
        h={54}
        title={isZh ? '失联观察窗' : 'Suspected Window'}
        lines={[isZh ? '容忍瞬时抖动，暂不剔除节点路由' : 'Tolerates blips; routes remain intact']}
        tone="amber"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />
      <NodeCard
        x={640}
        y={184}
        w={332}
        h={54}
        title={isZh ? 'GC 宽限保护期' : 'GC Pause Grace Buffer'}
        lines={[isZh ? '额外 +15s 防止 STW 误删路由，超时后清理' : '+15s absorbs GC pauses before route eviction']}
        tone="violet"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />

      {/* Bottom Left: Path A */}
      <GroupZone
        x={28}
        y={278}
        w={478}
        h={160}
        label={isZh ? '路径 A · 短暂抖动恢复' : 'Path A · Short Blip'}
        badge={isZh ? '< 200k 事件' : '< 200k EVENTS'}
        tone="emerald"
      />
      <NodeCard
        x={48}
        y={326}
        w={128}
        h={76}
        title={isZh ? '1. 快速重连' : '1. Reconnect'}
        lines={[isZh ? '携带上次游标' : 'Send last offset']}
        tone="sky"
        accent="top"
        titleSize={10.8}
        lineSize={9.2}
      />
      <Arrow x1={176} y1={364} x2={200} y2={364} tone="emerald" />
      <NodeCard
        x={203}
        y={326}
        w={128}
        h={76}
        title={isZh ? '2. 增量回放' : '2. Delta Replay'}
        lines={[isZh ? '7800 端口补差异' : 'Port 7800 diff']}
        tone="emerald"
        accent="top"
        titleSize={10.8}
        lineSize={9.2}
      />
      <Arrow x1={331} y1={364} x2={355} y2={364} tone="emerald" />
      <NodeCard
        x={358}
        y={326}
        w={128}
        h={76}
        title={isZh ? '3. 实时同步' : '3. Live Stream'}
        lines={[isZh ? '无全量抖动' : 'Zero route loss']}
        tone="emerald"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />
      <text x={267} y={422} fontFamily={FONT_SANS} fontSize="9.4" fill="var(--diag-text-subtle)" textAnchor="middle">
        {isZh ? '毫秒级追平 · 无快照开销' : 'Fast catch-up · no snapshot overhead'}
      </text>

      {/* Bottom Right: Path B */}
      <GroupZone
        x={534}
        y={278}
        w={478}
        h={160}
        label={isZh ? '路径 B · 冷启动 / 长时离线' : 'Path B · Cold Start / Long Outage'}
        badge={isZh ? '> 200k 事件' : '> 200k EVENTS'}
        tone="sky"
        dashed
      />
      <NodeCard
        x={554}
        y={326}
        w={128}
        h={76}
        title={isZh ? '1. 新建/超窗' : '1. Evicted / New'}
        lines={[isZh ? '超出回放缓冲' : 'Outside buffer']}
        tone="amber"
        accent="top"
        titleSize={10.8}
        lineSize={9.2}
      />
      <Arrow x1={682} y1={364} x2={706} y2={364} tone="sky" dashed />
      <NodeCard
        x={709}
        y={326}
        w={128}
        h={76}
        title={isZh ? '2. 全量快照' : '2. Full Snapshot'}
        lines={[isZh ? '拉取完整路由表' : 'Sync full routes']}
        tone="sky"
        accent="top"
        titleSize={10.8}
        lineSize={9.2}
      />
      <Arrow x1={837} y1={364} x2={861} y2={364} tone="emerald" />
      <NodeCard
        x={864}
        y={326}
        w={128}
        h={76}
        title={isZh ? '3. 续接增量' : '3. Resume Delta'}
        lines={[isZh ? '切回 7800 流' : 'Resume stream']}
        tone="emerald"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />
      <text x={773} y={422} fontFamily={FONT_SANS} fontSize="9.4" fill="var(--diag-text-subtle)" textAnchor="middle">
        {isZh ? '先一致性对齐，再无缝恢复增量订阅' : 'Consistent baseline first, then seamless delta stream'}
      </text>
    </DiagramFrame>
  );
};

export const DOMAIN_DIAGRAMS: Record<string, React.ComponentType<DiagramProps>> = {
  'domain-model-map': DomainModelMap,
  'session-lifecycle': SessionLifecycle,
  'session-takeover': SessionTakeover,
  'topic-wildcards': TopicWildcards,
  'qos-comparison': QosComparison,
  'qos1-sequence': Qos1Sequence,
  'qos2-sequence': Qos2Sequence,
  'req-resp-sequence': ReqRespSequence,
  'cluster-architecture': ClusterArchitecture,
  'cluster-cross-node-flow': ClusterCrossNodeFlow,
  'cluster-raft-failover': ClusterRaftFailover,
  'cluster-replicant-sync': ClusterReplicantSync,
};
