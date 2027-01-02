import React, {type ReactNode} from 'react';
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
} from '../primitives';

interface DiagramProps {
  isZh: boolean;
}

/**
 * 1. Shared Subscription — Broadcast vs Load-Balanced + Two-Level Cluster Round-Robin
 */
function SharedSubscriptionDiagram({isZh}: DiagramProps): ReactNode {
  const monoFont = FONT_MONO;
  const sansFont = FONT_SANS;

  return (
    <DiagramFrame
      width={1040}
      height={556}
      title={
        isZh
          ? '共享订阅 — 负载均衡 vs 广播投递'
          : 'Shared Subscription — Load Balancing vs Broadcast'
      }
      subtitle={
        isZh
          ? '跨集群节点的两级轮询分发，不同共享组各自独立接收完整消息流'
          : 'Two-level round-robin across cluster nodes with independent delivery per share group'
      }
      legend={[
        {label: isZh ? '本地投递' : 'Local', tone: 'emerald'},
        {label: isZh ? '跨节点 (7900)' : 'Cluster (7900)', tone: 'sky', dashed: true},
        {label: isZh ? '独立组' : 'Other Group', tone: 'violet', dashed: true},
        {label: isZh ? '广播' : 'Broadcast', tone: 'amber'},
      ]}
      ariaLabel={
        isZh
          ? '共享订阅对比图与跨节点两级轮询架构图'
          : 'Shared subscription comparison and two-level cluster round-robin diagram'
      }>
      {/* Top comparison strip: Normal vs Shared */}
      <GroupZone
        x={28}
        y={82}
        w={480}
        h={126}
        label={isZh ? '普通订阅（广播模式）' : 'Normal Subscription (Broadcast)'}
        badge={isZh ? '重复投递' : 'Duplicate'}
        tone="neutral"
      />
      <NodeCard
        x={46}
        y={122}
        w={88}
        h={62}
        title={isZh ? '发布端' : 'Publisher'}
        lines={['msg #1']}
        tone="amber"
        monoLine
        titleSize={11.2}
        lineSize={9.6}
      />
      <Arrow x1={134} y1={153} x2={214} y2={126} tone="amber" />
      <Arrow x1={134} y1={153} x2={214} y2={156} tone="amber" />
      <Arrow x1={134} y1={153} x2={214} y2={186} tone="amber" />
      {[
        {y: 113, text: isZh ? '客户端 A · #1' : 'Client A · #1'},
        {y: 143, text: isZh ? '客户端 B · #1' : 'Client B · #1'},
        {y: 173, text: isZh ? '客户端 C · #1' : 'Client C · #1'},
      ].map((row, idx) => (
        <g key={idx}>
          <rect
            x={218}
            y={row.y}
            width={132}
            height={25}
            rx={7}
            fill="var(--diag-card)"
            stroke={TONE_COLOR.amber.main}
            strokeOpacity={0.55}
            strokeWidth={1.1}
          />
          <text
            x={284}
            y={row.y + 16}
            fontFamily={sansFont}
            fontSize={9.8}
            fontWeight={600}
            fill="var(--diag-text)"
            textAnchor="middle">
            {row.text}
          </text>
        </g>
      ))}
      <NodeCard
        x={366}
        y={125}
        w={126}
        h={58}
        title={isZh ? '3 份拷贝' : '3× copies'}
        lines={[isZh ? '人人都会收到' : 'All get duplicates']}
        tone="amber"
        accent="left"
        subtle
        titleSize={11}
        lineSize={9.3}
      />

      {/* Right top: Shared subscription */}
      <GroupZone
        x={532}
        y={82}
        w={480}
        h={126}
        label={
          isZh
            ? '共享：$share/workers/...'
            : 'Shared: $share/workers/...'
        }
        badge={isZh ? '负载均衡' : 'Balanced'}
        tone="emerald"
      />
      <NodeCard
        x={550}
        y={122}
        w={88}
        h={62}
        title={isZh ? '发布端' : 'Publisher'}
        lines={['#1  #2  #3']}
        tone="emerald"
        monoLine
        titleSize={11.2}
        lineSize={9.4}
      />
      <Arrow x1={638} y1={153} x2={718} y2={126} tone="emerald" />
      <Arrow x1={638} y1={153} x2={718} y2={156} tone="emerald" />
      <Arrow x1={638} y1={153} x2={718} y2={186} tone="emerald" />
      {[
        {y: 113, text: isZh ? '成员 1 · 仅 #1' : 'Worker 1 · #1'},
        {y: 143, text: isZh ? '成员 2 · 仅 #2' : 'Worker 2 · #2'},
        {y: 173, text: isZh ? '成员 3 · 仅 #3' : 'Worker 3 · #3'},
      ].map((row, idx) => (
        <g key={idx}>
          <rect
            x={722}
            y={row.y}
            width={132}
            height={25}
            rx={7}
            fill="var(--diag-card)"
            stroke={TONE_COLOR.emerald.main}
            strokeOpacity={0.6}
            strokeWidth={1.1}
          />
          <text
            x={788}
            y={row.y + 16}
            fontFamily={sansFont}
            fontSize={9.8}
            fontWeight={600}
            fill="var(--diag-text)"
            textAnchor="middle">
            {row.text}
          </text>
        </g>
      ))}
      <NodeCard
        x={870}
        y={125}
        w={126}
        h={58}
        title={isZh ? '每组 1 份' : '1× per group'}
        lines={[isZh ? '按成员轮询分摊' : 'One member each']}
        tone="emerald"
        accent="left"
        subtle
        titleSize={11}
        lineSize={9.3}
      />

      {/* Main cluster diagram */}
      <NodeCard
        x={28}
        y={316}
        w={128}
        h={88}
        badge="MQTT"
        title={isZh ? '发布端' : 'Publisher'}
        lines={['sensors/+/temp', '#1, #2, #3']}
        tone="amber"
        monoLine
        titleSize={11.8}
        lineSize={9.6}
      />

      {/* Node-1 zone */}
      <GroupZone
        x={224}
        y={226}
        w={396}
        h={310}
        label={isZh ? 'Node-1（接入节点）' : 'Node-1 (Ingress)'}
        badge="Port 1883"
        tone="emerald"
      />

      <NodeCard
        x={242}
        y={302}
        w={172}
        h={116}
        badge={isZh ? '两级轮询' : '2-Level RR'}
        title={isZh ? '共享订阅分发器' : 'Shared Sub Router'}
        lines={
          isZh
            ? ['L1: 节点间轮询', 'L2: 节点内成员轮询', '各共享组互不干扰']
            : ['L1: Round-robin nodes', 'L2: Round-robin members', 'Per-group independent']
        }
        tone="emerald"
        titleSize={11.6}
        lineSize={9.6}
      />

      {/* Arrow Publisher -> Dispatcher */}
      <Arrow
        x1={156}
        y1={360}
        x2={240}
        y2={360}
        tone="amber"
        label="PUBLISH"
        labelOffsetY={-19}
      />

      {/* Local members A1 & A2 */}
      <NodeCard
        x={468}
        y={296}
        w={134}
        h={54}
        badge="analytics"
        title="A1"
        lines={[isZh ? '本地 · 收到 #1' : 'Local · gets #1']}
        tone="emerald"
        titleSize={12}
        lineSize={9.5}
      />
      <NodeCard
        x={468}
        y={366}
        w={134}
        h={54}
        badge="analytics"
        title="A2"
        lines={[isZh ? '本地 · 收到 #2' : 'Local · gets #2']}
        tone="emerald"
        titleSize={12}
        lineSize={9.5}
      />

      <Arrow x1={414} y1={340} x2={466} y2={323} tone="emerald" />
      <Arrow x1={414} y1={378} x2={466} y2={393} tone="emerald" />

      {/* Group isolation note inside Node-1 */}
      <NodeCard
        x={242}
        y={464}
        w={360}
        h={54}
        title={isZh ? '共享组彼此独立' : 'Independent Share Groups'}
        lines={[
          isZh
            ? 'analytics 与 archive 两组各自收到完整消息流 (#1, #2, #3)'
            : 'analytics & archive each receive the full stream (#1, #2, #3)',
        ]}
        tone="neutral"
        subtle
        titleSize={10.8}
        lineSize={9.4}
      />

      {/* Node-2 zone */}
      <GroupZone
        x={720}
        y={226}
        w={292}
        h={310}
        label={isZh ? 'Node-2（远端节点）' : 'Node-2 (Peer Node)'}
        badge="Port 7900"
        tone="sky"
      />

      <NodeCard
        x={742}
        y={282}
        w={248}
        h={74}
        badge="analytics"
        title={isZh ? 'A3（远端成员）' : 'A3 (Remote Member)'}
        lines={[
          isZh ? '与 A1/A2 同属 analytics 组' : 'Same analytics group as A1/A2',
          isZh ? '收到 #3（均摊 1/3 流量）' : 'Gets #3 (1/3 load share)',
        ]}
        tone="sky"
        titleSize={11.8}
        lineSize={9.6}
      />

      <NodeCard
        x={742}
        y={390}
        w={248}
        h={78}
        badge="archive"
        title={isZh ? 'B1（独立共享组）' : 'B1 (Separate Group)'}
        lines={[
          isZh ? '属于独立共享组 archive' : 'Belongs to archive group',
          isZh ? '收到完整 #1, #2, #3' : 'Gets full #1, #2, #3',
        ]}
        tone="violet"
        titleSize={11.8}
        lineSize={9.6}
      />

      {/* Small mono topic badge inside Node-2 bottom */}
      <text
        x={866}
        y={503}
        fontFamily={monoFont}
        fontSize={9.2}
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        $share/analytics · $share/archive
      </text>

      {/* Cross-node curved arrows routed cleanly above A1 and below A2 */}
      <CurvedArrow
        d="M 380 302 C 396 268, 434 268, 496 268 L 656 268 C 700 268, 706 310, 740 315"
        tone="sky"
        dashed
        label={isZh ? '7900 投递计划' : '7900 · plan'}
        labelX={670}
        labelY={268}
      />
      <CurvedArrow
        d="M 380 418 C 396 444, 434 444, 496 444 L 656 444 C 700 444, 706 434, 740 430"
        tone="violet"
        dashed
        label={isZh ? 'archive 全量' : 'archive · all'}
        labelX={670}
        labelY={444}
      />
    </DiagramFrame>
  );
}

/**
 * 2. Retained Message — Bulletin Board / 公告栏置顶帖 Analogy
 */
function RetainedMessageDiagram({isZh}: DiagramProps): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={524}
      title={
        isZh
          ? '保留消息（Retained）— 公告栏置顶帖模型'
          : 'Retained Message — The Bulletin Board Analogy'
      }
      subtitle={
        isZh
          ? '普通消息发完即逝；保留消息像置顶帖一样留在主题上，新订阅者立即收到最新状态'
          : 'Normal messages vanish after delivery; retained messages stay pinned for late subscribers'
      }
      legend={[
        {label: isZh ? '发布消息' : 'Publish', tone: 'emerald'},
        {label: isZh ? '晚到订阅' : 'Late Sub', tone: 'sky'},
        {label: isZh ? '清空置顶' : 'Clear', tone: 'rose', dashed: true},
      ]}
      ariaLabel={
        isZh
          ? '保留消息与普通消息的公告栏对比示意图'
          : 'Comparison diagram showing normal vs retained messages using a bulletin board analogy'
      }>
      {/* Left panel: Normal message */}
      <GroupZone
        x={28}
        y={84}
        w={480}
        h={324}
        label={isZh ? '普通消息（retain = false）' : 'Normal Message (retain = false)'}
        badge={isZh ? '发完即逝' : 'Transient'}
        tone="neutral"
      />
      <NodeCard
        x={46}
        y={128}
        w={120}
        h={66}
        title={isZh ? '传感器' : 'Sensor'}
        lines={['room/temp', '24°C']}
        tone="neutral"
        monoLine
        titleSize={11.5}
        lineSize={9.6}
      />
      <Arrow
        x1={166}
        y1={161}
        x2={292}
        y2={161}
        tone="neutral"
        label="retain=false"
        labelOffsetY={-19}
      />
      <NodeCard
        x={294}
        y={128}
        w={196}
        h={66}
        badge={isZh ? '不留存' : 'No Storage'}
        title={isZh ? '主题：room/temp' : 'Topic: room/temp'}
        lines={[isZh ? '（公告栏保持空白）' : '(board stays empty)']}
        tone="neutral"
        subtle
        titleSize={11.2}
        lineSize={9.5}
      />

      {/* Time divider */}
      <line
        x1={46}
        y1={224}
        x2={490}
        y2={224}
        stroke="var(--diag-divider)"
        strokeWidth={1.2}
        strokeDasharray="5 4"
      />
      <Pill
        x={268}
        y={224}
        label={isZh ? '稍后，新客户端上线' : 'Later, a new client joins'}
        tone="neutral"
        fontSize={9}
        centered
      />

      <NodeCard
        x={46}
        y={254}
        w={150}
        h={68}
        title={isZh ? '晚到订阅者' : 'Late Subscriber'}
        lines={['SUB room/temp']}
        tone="amber"
        monoLine
        titleSize={11.2}
        lineSize={9.5}
      />
      <Arrow
        x1={196}
        y1={288}
        x2={292}
        y2={288}
        tone="amber"
        dashed
        label="SUB"
        labelOffsetY={-17}
      />
      <NodeCard
        x={294}
        y={254}
        w={196}
        h={68}
        title={isZh ? '收不到任何消息' : 'Receives Nothing'}
        lines={[isZh ? '只能苦等下次发布' : 'Waits for next publish']}
        tone="neutral"
        subtle
        titleSize={11.2}
        lineSize={9.5}
      />

      <NodeCard
        x={46}
        y={346}
        w={444}
        h={44}
        title={
          isZh
            ? '只有发布当时在线的订阅者看到了 24°C'
            : 'Only subscribers online at publish time saw 24°C'
        }
        tone="neutral"
        accent="left"
        subtle
        titleSize={10.2}
      />

      {/* Right panel: Retained message */}
      <GroupZone
        x={532}
        y={84}
        w={480}
        h={324}
        label={isZh ? '保留消息（retain = true）' : 'Retained Message (retain = true)'}
        badge={isZh ? '置顶帖' : 'Pinned Post'}
        tone="emerald"
      />
      <NodeCard
        x={550}
        y={128}
        w={120}
        h={66}
        title={isZh ? '传感器' : 'Sensor'}
        lines={['device/status', '"online"']}
        tone="emerald"
        monoLine
        titleSize={11.5}
        lineSize={9.5}
      />
      <Arrow
        x1={670}
        y1={161}
        x2={796}
        y2={161}
        tone="emerald"
        label="retain=true"
        labelOffsetY={-19}
      />
      <NodeCard
        x={798}
        y={128}
        w={196}
        h={66}
        badge="cf_retained"
        title={isZh ? '置顶：device/status' : 'Pinned: device/status'}
        lines={[isZh ? '最新值："online"' : 'Latest: "online"']}
        tone="emerald"
        monoLine
        titleSize={11.1}
        lineSize={9.5}
      />

      {/* Time divider */}
      <line
        x1={550}
        y1={224}
        x2={994}
        y2={224}
        stroke={TONE_COLOR.emerald.main}
        strokeOpacity={0.35}
        strokeWidth={1.2}
        strokeDasharray="5 4"
      />
      <Pill
        x={772}
        y={224}
        label={isZh ? '稍后，新客户端上线' : 'Later, a new client joins'}
        tone="emerald"
        fontSize={9}
        centered
      />

      <NodeCard
        x={550}
        y={254}
        w={150}
        h={68}
        title={isZh ? '晚到订阅者' : 'Late Subscriber'}
        lines={['SUB device/status']}
        tone="sky"
        monoLine
        titleSize={11.2}
        lineSize={9.2}
      />
      <Arrow
        x1={700}
        y1={273}
        x2={796}
        y2={273}
        tone="neutral"
        dashed
        label="SUB"
        labelOffsetY={-12}
      />
      <Arrow
        x1={796}
        y1={305}
        x2={700}
        y2={305}
        tone="sky"
        label="RETAIN=1"
        labelOffsetY={12}
      />
      <NodeCard
        x={798}
        y={254}
        w={196}
        h={68}
        badge={isZh ? '立即下发' : 'Immediate'}
        title={isZh ? '立刻收到 "online"' : 'Gets "online" Now'}
        lines={[isZh ? '每主题只保留最新 1 条' : '1 latest msg per topic']}
        tone="sky"
        titleSize={11.2}
        lineSize={9.5}
      />

      <NodeCard
        x={550}
        y={346}
        w={444}
        h={44}
        title={
          isZh
            ? '新订阅者秒获最新状态；新保留消息自动覆盖旧置顶'
            : 'Newcomers see current state instantly; new publish overwrites pin'
        }
        tone="emerald"
        accent="left"
        subtle
        titleSize={10.2}
      />

      {/* Bottom strip: How to clear */}
      <GroupZone
        x={28}
        y={426}
        w={984}
        h={78}
        label={isZh ? '如何清空置顶的保留消息？' : 'How to Clear a Retained Message'}
        badge={isZh ? '删除操作' : 'Delete'}
        tone="rose"
        dashed
      />
      <NodeCard
        x={46}
        y={454}
        w={222}
        h={38}
        title={isZh ? '发布：payload="" + retain=true' : 'payload="" + retain=true'}
        tone="rose"
        titleSize={10.2}
      />
      <Arrow
        x1={268}
        y1={473}
        x2={376}
        y2={473}
        tone="rose"
        dashed
        label={isZh ? '空载荷清除' : 'Empty payload'}
        labelOffsetY={-16}
      />
      <NodeCard
        x={378}
        y={454}
        w={286}
        h={38}
        title={
          isZh
            ? 'Broker 删除 cf_retained 中该主题记录'
            : 'Broker removes entry from cf_retained'
        }
        tone="neutral"
        subtle
        titleSize={10.2}
      />
      <Arrow
        x1={664}
        y1={473}
        x2={748}
        y2={473}
        tone="neutral"
        dashed
        label={isZh ? '结果' : 'Result'}
        labelOffsetY={-16}
      />
      <NodeCard
        x={750}
        y={454}
        w={244}
        h={38}
        title={
          isZh ? '后续新订阅者不再收到旧值' : 'Future subscribers get nothing'
        }
        tone="emerald"
        subtle
        titleSize={10.2}
      />
    </DiagramFrame>
  );
}

/**
 * 3. Will Message (LWT) — Sequence Diagram with 4 Outcomes
 */
function WillMessageLwtDiagram({isZh}: DiagramProps): ReactNode {
  return (
    <SequenceDiagram
      width={1040}
      title={
        isZh
          ? '遗嘱消息（LWT）— 注册校验与 4 种触发结果'
          : 'Will Message (LWT) — Registration & 4 Outcomes'
      }
      subtitle={
        isZh
          ? '建连时完成 ACL 校验并持久化到 cf_will，按断开方式与重连时机决定丢弃、延迟取消或发布'
          : 'ACL-checked and persisted in cf_will on CONNECT; resolved cleanly across all 4 disconnect paths'
      }
      legend={[
        {label: isZh ? '正常 / 取消' : 'Normal / Cancel', tone: 'emerald'},
        {label: isZh ? '存储操作' : 'Store', tone: 'violet'},
        {label: isZh ? '触发发布' : 'Publish Will', tone: 'rose'},
      ]}
      actors={[
        {
          id: 'device',
          label: isZh ? '设备-42' : 'Device-42',
          sublabel: isZh ? 'MQTT 客户端' : 'MQTT Client',
          tone: 'sky',
        },
        {
          id: 'broker',
          label: 'JMQX Broker',
          sublabel: isZh ? '认证 · 鉴权 · 会话' : 'Auth · ACL · Session',
          tone: 'emerald',
        },
        {
          id: 'store',
          label: isZh ? '遗嘱存储' : 'Will Store',
          sublabel: 'cf_will (RocksDB)',
          tone: 'violet',
        },
        {
          id: 'subs',
          label: isZh ? '订阅端' : 'Subscribers',
          sublabel: 'status/device-42',
          tone: 'amber',
        },
      ]}
      steps={[
        {
          kind: 'divider',
          label: isZh ? '建连阶段：校验并登记遗嘱' : 'Setup on CONNECT',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'device',
          to: 'broker',
          label: isZh ? 'CONNECT 携带遗嘱' : 'CONNECT + Will',
          sublabel: 'topic="status/device-42", payload="offline"',
          tone: 'sky',
        },
        {
          kind: 'self',
          actor: 'broker',
          label: isZh ? '校验 PUBLISH ACL (拒→0x87)' : 'PUBLISH ACL (deny→0x87)',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'store',
          label: isZh ? '持久化遗嘱' : 'Persist Will',
          tone: 'violet',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'device',
          label: 'CONNACK (0x00)',
          tone: 'emerald',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh
            ? '情形 1 · 正常断开 DISCONNECT (0x00) — 丢弃遗嘱'
            : 'Case 1 · Normal DISCONNECT (0x00) — Discard Will',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'device',
          to: 'broker',
          label: 'DISCONNECT (0x00)',
          tone: 'emerald',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'store',
          label: isZh ? '丢弃遗嘱' : 'Discard Will',
          tone: 'neutral',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh
            ? '情形 2 · 携带遗嘱断开 DISCONNECT (0x04) — 立即发布'
            : 'Case 2 · DISCONNECT (0x04) — Publish Immediately',
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'device',
          to: 'broker',
          label: 'DISCONNECT (0x04)',
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'subs',
          label: isZh ? '立即发布遗嘱' : 'Publish Will now',
          tone: 'rose',
        },
        {
          kind: 'divider',
          label: isZh
            ? '情形 3 · 异常掉线 + 窗口内重连 — 取消遗嘱'
            : 'Case 3 · Abnormal Drop + Reconnect in Window — Cancel Will',
          tone: 'sky',
        },
        {
          kind: 'note',
          actors: ['device', 'broker'],
          label: isZh
            ? '连接中断 → 启动定时器：min(遗嘱延迟, 会话过期)'
            : 'TCP drop → wait min(Will Delay, Session Expiry)',
          tone: 'amber',
        },
        {
          kind: 'msg',
          from: 'device',
          to: 'broker',
          label: isZh ? '到期前重连' : 'Reconnect in time',
          tone: 'sky',
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'store',
          label: isZh ? '取消遗嘱' : 'Cancel Will',
          tone: 'emerald',
          dashed: true,
        },
        {
          kind: 'divider',
          label: isZh
            ? '情形 4 · 异常掉线 + 等待超时 — 发布离线告警'
            : 'Case 4 · Abnormal Drop + Timeout — Publish Offline Alert',
          tone: 'rose',
        },
        {
          kind: 'note',
          actors: ['broker', 'store'],
          label: isZh
            ? '超过 min(Will Delay, Session Expiry) 仍未重连'
            : 'Timer expires before reconnect',
          tone: 'rose',
        },
        {
          kind: 'msg',
          from: 'store',
          to: 'broker',
          label: isZh ? '读取遗嘱' : 'Load Will',
          tone: 'violet',
          dashed: true,
        },
        {
          kind: 'msg',
          from: 'broker',
          to: 'subs',
          label: isZh ? '发布 "offline" 告警' : 'Publish "offline"',
          tone: 'rose',
        },
      ]}
    />
  );
}

/**
 * 4. Persistence Architecture — Sharded AsyncStoreExecutor + UnifiedRocksDbEngine + 3-Tier Durability
 */
function PersistenceArchitectureDiagram({isZh}: DiagramProps): ReactNode {
  const cfs = [
    'default',
    'cf_retained',
    'cf_qos1',
    'cf_qos2',
    'cf_will',
    'cf_mqueue',
    'cf_session',
    'cf_admin',
    'cf_builtin_auth',
  ];

  return (
    <DiagramFrame
      width={1040}
      height={530}
      title={
        isZh
          ? '持久化架构 — 分片异步写入与统一 RocksDB 引擎'
          : 'Persistence Architecture — Sharded Async Write & RocksDB'
      }
      subtitle={
        isZh
          ? 'Netty 网络线程与磁盘 I/O 解耦，按 clientId 哈希分片保证单客户端写序'
          : 'Non-blocking Netty I/O threads decoupled from disk via per-client ordered queues'
      }
      legend={[
        {label: isZh ? '异步入队' : 'Async Enqueue', tone: 'amber'},
        {label: isZh ? '批量刷盘' : 'Batch Flush', tone: 'emerald'},
      ]}
      ariaLabel={
        isZh
          ? 'JMQX 持久化架构与三档持久性策略图'
          : 'JMQX persistence architecture and 3-tier durability spectrum diagram'
      }>
      {/* Stage 1: Netty Protocol Threads */}
      <GroupZone
        x={28}
        y={92}
        w={178}
        h={244}
        label={isZh ? 'Netty 协议线程' : 'Netty I/O Threads'}
        badge={isZh ? '非阻塞' : 'Fast'}
        tone="sky"
      />
      {[
        {y: 134, title: 'EventLoop #1', line: 'PUBLISH / ACK'},
        {y: 198, title: 'EventLoop #2', line: 'Session / Sub'},
        {y: 262, title: 'EventLoop #N', line: 'Will / Retain'},
      ].map((item, idx) => (
        <NodeCard
          key={idx}
          x={44}
          y={item.y}
          w={146}
          h={52}
          title={item.title}
          lines={[item.line]}
          tone="sky"
          monoLine
          titleSize={10.8}
          lineSize={9.2}
        />
      ))}

      {/* Stage 2: AsyncStoreExecutor */}
      <GroupZone
        x={276}
        y={92}
        w={290}
        h={244}
        label="AsyncStoreExecutor"
        badge={isZh ? '哈希绑定' : 'Hash Pinned'}
        tone="amber"
      />
      <rect
        x={294}
        y={126}
        width={254}
        height={26}
        rx={7}
        fill={TONE_COLOR.amber.soft}
        stroke={TONE_COLOR.amber.main}
        strokeOpacity={0.55}
        strokeWidth={1}
      />
      <text
        x={421}
        y={143}
        fontFamily={FONT_MONO}
        fontSize={9.8}
        fontWeight={700}
        fill={TONE_COLOR.amber.text}
        textAnchor="middle">
        Hash(clientId) % workers
      </text>

      {[
        {
          y: 166,
          title: isZh ? '队列 0 · 容量 20,000' : 'Worker 0 · cap 20,000',
          line: isZh ? '单客户端严格保序' : 'Ordered per clientId',
        },
        {
          y: 220,
          title: isZh ? '队列 1 · 容量 20,000' : 'Worker 1 · cap 20,000',
          line: isZh ? '单批合并 ≤ 256 条' : 'Batch flush ≤ 256',
        },
        {
          y: 274,
          title: isZh ? '队列 K · 容量 20,000' : 'Worker K · cap 20,000',
          line: isZh ? '无跨线程锁竞争' : 'Zero cross-thread lock',
        },
      ].map((q, idx) => (
        <NodeCard
          key={idx}
          x={294}
          y={q.y}
          w={254}
          h={46}
          title={q.title}
          lines={[q.line]}
          tone="amber"
          accent="left"
          align="left"
          titleSize={10.5}
          lineSize={9.1}
        />
      ))}

      {/* Arrows Netty -> AsyncStoreExecutor */}
      <line
        x1={190}
        y1={160}
        x2={228}
        y2={214}
        stroke={TONE_COLOR.amber.main}
        strokeWidth={1.5}
        strokeOpacity={0.65}
      />
      <line
        x1={190}
        y1={288}
        x2={228}
        y2={214}
        stroke={TONE_COLOR.amber.main}
        strokeWidth={1.5}
        strokeOpacity={0.65}
      />
      <Arrow
        x1={190}
        y1={214}
        x2={274}
        y2={214}
        tone="amber"
        label={isZh ? '哈希入队' : 'enqueue'}
        labelOffsetY={-20}
      />

      {/* Stage 3: UnifiedRocksDbEngine */}
      <GroupZone
        x={646}
        y={92}
        w={366}
        h={244}
        label="UnifiedRocksDbEngine"
        badge="LZ4 + Bloom"
        tone="emerald"
      />
      <rect
        x={664}
        y={126}
        width={330}
        height={26}
        rx={7}
        fill="var(--diag-pill-bg)"
        stroke="var(--diag-pill-border)"
        strokeWidth={1}
      />
      <text
        x={829}
        y={143}
        fontFamily={FONT_MONO}
        fontSize={9.8}
        fontWeight={700}
        fill="var(--diag-text)"
        textAnchor="middle">
        data/jmqx-rocksdb
      </text>

      {/* 3x3 exact column families */}
      {cfs.map((cf, i) => {
        const col = i % 3;
        const row = Math.floor(i / 3);
        const cx = 664 + col * 112;
        const cy = 166 + row * 46;
        return (
          <g key={cf}>
            <rect
              x={cx}
              y={cy}
              width={106}
              height={36}
              rx={7}
              fill="var(--diag-card)"
              stroke={TONE_COLOR.emerald.main}
              strokeOpacity={0.55}
              strokeWidth={1.1}
            />
            <text
              x={cx + 53}
              y={cy + 22}
              fontFamily={FONT_MONO}
              fontSize={9.1}
              fontWeight={650}
              fill={TONE_COLOR.emerald.text}
              textAnchor="middle">
              {cf}
            </text>
          </g>
        );
      })}
      <text
        x={829}
        y={320}
        fontFamily={FONT_SANS}
        fontSize={9.4}
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        {isZh
          ? '9 个共享列族 · 64 MB 统一块缓存 · 10-bit Bloom 过滤'
          : '9 shared column families · 64 MB LRU cache · 10-bit Bloom'}
      </text>

      {/* Arrow AsyncStoreExecutor -> RocksDB */}
      <Arrow
        x1={566}
        y1={214}
        x2={644}
        y2={214}
        tone="emerald"
        label={isZh ? '批量 ≤256' : 'batch ≤256'}
        labelOffsetY={-20}
      />

      {/* Bottom strip: 3-tier Durability Spectrum */}
      <GroupZone
        x={28}
        y={358}
        w={984}
        h={148}
        label={isZh ? '三档持久化策略对比（吞吐 vs 可靠性）' : '3-Tier Durability Spectrum'}
        badge={isZh ? '可按场景配置' : 'Configurable'}
        tone="violet"
      />

      <NodeCard
        x={46}
        y={396}
        w={290}
        h={94}
        badge={isZh ? '吞吐最快' : 'Fastest'}
        title="memory_first"
        lines={
          isZh
            ? ['内存优先 + 异步后台落盘', '适合可容忍偶发丢失的高频遥测']
            : ['In-memory + async background flush', 'Best for ephemeral high-rate telemetry']
        }
        tone="sky"
        titleSize={12.2}
        lineSize={9.6}
      />

      <Arrow x1={336} y1={443} x2={372} y2={443} tone="neutral" />

      <NodeCard
        x={375}
        y={396}
        w={290}
        h={94}
        badge={isZh ? '默认推荐' : 'Default'}
        title="balanced (WAL)"
        lines={
          isZh
            ? ['开启 RocksDB WAL（不逐批 fsync）', '进程崩溃后可完整恢复已确认状态']
            : ['RocksDB WAL enabled (no per-batch fsync)', 'Survives JVM crash cleanly']
        }
        tone="emerald"
        titleSize={12.2}
        lineSize={9.6}
      />

      <Arrow x1={665} y1={443} x2={701} y2={443} tone="neutral" />

      <NodeCard
        x={704}
        y={396}
        w={290}
        h={94}
        badge={isZh ? '掉电安全' : 'Strongest'}
        title="strict (fsync)"
        lines={
          isZh
            ? ['每批强制执行 WAL fsync 刷盘', '面向金融/工业等掉电级强持久场景']
            : ['Sync WAL fsync on every WriteBatch', 'Survives sudden power loss']
        }
        tone="rose"
        titleSize={12.2}
        lineSize={9.6}
      />
    </DiagramFrame>
  );
}

/**
 * 5. Authentication Pipeline — Short-Circuit Provider Chain
 */
function AuthPipelineDiagram({isZh}: DiagramProps): ReactNode {
  const providers: Array<{label: string; tone: 'emerald' | 'sky' | 'violet' | 'amber' | 'neutral'}> = [
    {label: isZh ? '内置 DB' : 'Built-in', tone: 'emerald'},
    {label: isZh ? '文件' : 'File', tone: 'sky'},
    {label: 'HTTP', tone: 'violet'},
    {label: 'Redis', tone: 'amber'},
    {label: 'JDBC', tone: 'neutral'},
  ];

  return (
    <DiagramFrame
      width={1040}
      height={386}
      title={isZh ? '认证流水线（CONNECT 阶段）' : 'Authentication Pipeline (CONNECT)'}
      subtitle={
        isZh
          ? '短路责任链：任意认证源返回 ALLOW 或 DENY 即刻终止后续调用'
          : 'Short-circuit chain: first ALLOW or DENY decision stops further provider calls'
      }
      legend={[
        {label: isZh ? '放行 / 继续' : 'Allow / Next', tone: 'emerald'},
        {label: isZh ? '拒绝连接' : 'Reject', tone: 'rose'},
      ]}
      ariaLabel={
        isZh ? 'JMQX CONNECT 认证流水线图' : 'JMQX CONNECT authentication pipeline diagram'
      }>
      {/* Step 0: MQTT CONNECT */}
      <NodeCard
        x={28}
        y={144}
        w={128}
        h={92}
        badge={isZh ? '入口' : 'Entry'}
        title="CONNECT"
        lines={['clientId, user', 'password, TLS']}
        tone="sky"
        monoLine
        titleSize={11.8}
        lineSize={9.3}
      />

      <Arrow x1={156} y1={190} x2={192} y2={190} tone="sky" />

      {/* Step 1: Blacklist Check */}
      <NodeCard
        x={194}
        y={144}
        w={136}
        h={92}
        badge={isZh ? '第 1 步' : 'Step 1'}
        title={isZh ? '黑名单检查' : 'Blacklist'}
        lines={['clientId / IP', 'username']}
        tone="rose"
        monoLine
        titleSize={11.5}
        lineSize={9.3}
      />

      {/* Blacklist Hit -> Reject */}
      <Arrow
        x1={262}
        y1={236}
        x2={262}
        y2={288}
        tone="rose"
        label={isZh ? '命中' : 'Hit'}
        labelOffsetX={28}
      />
      <NodeCard
        x={194}
        y={290}
        w={136}
        h={58}
        title="CONNACK 0x86"
        lines={[isZh ? '立即拒绝连接' : 'Reject immediately']}
        tone="rose"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />

      {/* Blacklist Miss -> Chain */}
      <Arrow
        x1={330}
        y1={190}
        x2={374}
        y2={190}
        tone="emerald"
        label={isZh ? '未命中' : 'Miss'}
        labelOffsetY={-20}
      />

      {/* Step 2: Provider Chain GroupZone */}
      <GroupZone
        x={376}
        y={104}
        w={438}
        h={168}
        label={isZh ? '认证源责任链（短路求值）' : 'Provider Chain (Short-Circuit)'}
        badge={isZh ? '首次命中生效' : 'First Hit Wins'}
        tone="amber"
      />

      {providers.map((p, idx) => {
        const px = 392 + idx * 84;
        return (
          <g key={p.label}>
            <NodeCard
              x={px}
              y={148}
              w={68}
              h={66}
              title={p.label}
              tone={p.tone}
              titleSize={10.4}
            />
            {idx < providers.length - 1 && (
              <Arrow x1={px + 68} y1={181} x2={px + 82} y2={181} tone="amber" />
            )}
          </g>
        );
      })}

      <text
        x={595}
        y={246}
        fontFamily={FONT_SANS}
        fontSize={9.6}
        fontWeight={600}
        fill={TONE_COLOR.amber.text}
        textAnchor="middle">
        {isZh
          ? '返回 IGNORE 继续下一个 · 返回 ALLOW / DENY 立即短路终止'
          : 'IGNORE → try next provider  ·  ALLOW / DENY → short-circuit stop'}
      </text>

      {/* Outcome stack */}
      <NodeCard
        x={858}
        y={110}
        w={154}
        h={74}
        badge={isZh ? '放行' : 'Pass'}
        title="ALLOW"
        lines={[
          isZh ? '进入 ACL 鉴权' : 'Continue to ACL',
          'CONNACK 0x00',
        ]}
        tone="emerald"
        titleSize={12}
        lineSize={9.4}
      />
      <NodeCard
        x={858}
        y={202}
        w={154}
        h={74}
        badge={isZh ? '拒绝' : 'Reject'}
        title="DENY"
        lines={[
          'CONNACK 0x86',
          isZh ? '关闭 TCP 连接' : 'Close socket',
        ]}
        tone="rose"
        titleSize={12}
        lineSize={9.4}
      />

      <Arrow x1={814} y1={148} x2={856} y2={148} tone="emerald" />
      <Arrow x1={814} y1={238} x2={856} y2={238} tone="rose" />

      {/* Bottom fallback note */}
      <NodeCard
        x={376}
        y={294}
        w={438}
        h={54}
        title={
          isZh
            ? '所有认证源均返回 IGNORE？'
            : 'No Provider Returns ALLOW or DENY?'
        }
        lines={[
          isZh
            ? '回退到默认策略（生产环境建议设为拒绝，返回 0x86）'
            : 'Falls back to default policy (recommended: deny → 0x86)',
        ]}
        tone="neutral"
        subtle
        titleSize={10.8}
        lineSize={9.4}
      />
    </DiagramFrame>
  );
}

/**
 * 6. Authorization Pipeline (ACL)
 */
function AclPipelineDiagram({isZh}: DiagramProps): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={392}
      title={isZh ? '授权流水线（ACL 鉴权）' : 'Authorization Pipeline (ACL)'}
      subtitle={
        isZh
          ? '对每次 PUBLISH / SUBSCRIBE 执行鉴权，系统保留主题强制保护'
          : 'Evaluated on every PUBLISH and SUBSCRIBE with strict guardrails for system topics'
      }
      legend={[
        {label: isZh ? '放行' : 'Allow', tone: 'emerald'},
        {label: isZh ? '回退策略' : 'Default', tone: 'amber'},
        {label: isZh ? '拒绝 (0x87)' : 'Deny (0x87)', tone: 'rose'},
      ]}
      ariaLabel={
        isZh ? 'JMQX ACL 授权流水线图' : 'JMQX ACL authorization pipeline diagram'
      }>
      {/* Request */}
      <NodeCard
        x={28}
        y={148}
        w={120}
        h={88}
        badge={isZh ? '请求' : 'Request'}
        title="PUB / SUB"
        lines={['topic, action', 'clientId, QoS']}
        tone="sky"
        monoLine
        titleSize={11.5}
        lineSize={9.2}
      />

      <Arrow x1={148} y1={192} x2={178} y2={192} tone="sky" />

      {/* $SYS / $share Guard */}
      <NodeCard
        x={180}
        y={148}
        w={150}
        h={88}
        badge={isZh ? '强制保护' : 'Guard'}
        title="$SYS / $share"
        lines={[
          isZh ? '客户端发布请求' : 'Client PUBLISH',
          isZh ? '一律禁止' : 'always blocked',
        ]}
        tone="rose"
        titleSize={11.5}
        lineSize={9.4}
      />

      {/* Down arrow -> DENY 0x87 */}
      <Arrow
        x1={255}
        y1={236}
        x2={255}
        y2={292}
        tone="rose"
        label={isZh ? '发布禁止' : 'PUB'}
        labelOffsetX={34}
      />
      <NodeCard
        x={180}
        y={294}
        w={150}
        h={56}
        title="DENY (0x87)"
        lines={[isZh ? '系统保留主题保护' : 'Reserved topic guard']}
        tone="rose"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />

      <Arrow x1={330} y1={192} x2={362} y2={192} tone="emerald" />

      {/* Superuser Check */}
      <NodeCard
        x={364}
        y={148}
        w={130}
        h={88}
        badge={isZh ? '快路径' : 'Fast Path'}
        title={isZh ? '超级用户？' : 'Superuser?'}
        lines={[
          isZh ? '管理员标记' : 'Admin flag /',
          isZh ? '直接放行' : 'role check',
        ]}
        tone="emerald"
        titleSize={11.5}
        lineSize={9.4}
      />

      {/* Superuser bypass arrow cleanly above ACL Chain */}
      <CurvedArrow
        d="M 429 148 L 429 102 L 828 102 C 844 102, 850 132, 866 132"
        tone="emerald"
        label={isZh ? '是 → 直接放行' : 'Yes → ALLOW'}
        labelX={648}
        labelY={102}
      />

      <Arrow
        x1={494}
        y1={192}
        x2={528}
        y2={192}
        tone="neutral"
        label={isZh ? '否' : 'No'}
        labelOffsetY={-18}
      />

      {/* ACL Provider Chain */}
      <GroupZone
        x={530}
        y={128}
        w={298}
        h={140}
        label={isZh ? 'ACL 规则源链' : 'ACL Chain'}
        badge={isZh ? '按序匹配' : 'Ordered'}
        tone="amber"
      />
      {[
        {x: 546, y: 164, label: isZh ? '文件 File' : 'File', tone: 'sky' as const},
        {x: 636, y: 164, label: isZh ? '内置 DB' : 'Built-in', tone: 'emerald' as const},
        {x: 726, y: 164, label: 'HTTP', tone: 'violet' as const},
        {x: 591, y: 212, label: 'Redis', tone: 'amber' as const},
        {x: 681, y: 212, label: 'JDBC', tone: 'neutral' as const},
      ].map((chip) => (
        <g key={chip.label}>
          <rect
            x={chip.x}
            y={chip.y}
            width={82}
            height={36}
            rx={8}
            fill="var(--diag-card)"
            stroke={TONE_COLOR[chip.tone].main}
            strokeOpacity={0.65}
            strokeWidth={1.2}
          />
          <text
            x={chip.x + 41}
            y={chip.y + 22}
            fontFamily={FONT_SANS}
            fontSize={10.1}
            fontWeight={650}
            fill="var(--diag-text)"
            textAnchor="middle">
            {chip.label}
          </text>
        </g>
      ))}

      {/* Right Outcome Column */}
      <NodeCard
        x={868}
        y={114}
        w={144}
        h={64}
        title="ALLOW"
        lines={[isZh ? '正常放行投递' : 'Proceed normally']}
        tone="emerald"
        titleSize={11.8}
        lineSize={9.4}
      />
      <NodeCard
        x={868}
        y={196}
        w={144}
        h={64}
        title={isZh ? '默认策略' : 'Default Policy'}
        lines={[isZh ? '按配置放行 / 拒绝' : 'ALLOW or DENY']}
        tone="amber"
        titleSize={11.2}
        lineSize={9.4}
      />
      <NodeCard
        x={868}
        y={278}
        w={144}
        h={64}
        title="DENY (0x87)"
        lines={[isZh ? '未授权，拒绝执行' : 'Not authorized']}
        tone="rose"
        titleSize={11.2}
        lineSize={9.4}
      />

      <Arrow x1={828} y1={154} x2={866} y2={154} tone="emerald" />
      <Arrow x1={828} y1={228} x2={866} y2={228} tone="amber" />
      <CurvedArrow
        d="M 828 256 C 844 256, 846 310, 866 310"
        tone="rose"
      />

      {/* Bottom tip */}
      <NodeCard
        x={364}
        y={298}
        w={464}
        h={48}
        title={
          isZh
            ? '提示：MQTT 5 返回 PUBACK/SUBACK 0x87；MQTT 3.1.1 静默丢弃未授权发布'
            : 'MQTT 5 returns PUBACK/SUBACK 0x87; MQTT 3.1.1 drops unauthorized PUBLISH'
        }
        tone="neutral"
        subtle
        titleSize={9.8}
      />
    </DiagramFrame>
  );
}

/**
 * 7. Rate Limit Layers — 5-Layer Defense-in-Depth Funnel
 */
function RateLimitLayersDiagram({isZh}: DiagramProps): ReactNode {
  const cx = 368;
  const layers = [
    {
      w: 660,
      tone: 'sky' as const,
      badge: 'L1',
      title: isZh ? '第 1 层 · CONNECT 建连限流' : 'Layer 1 · CONNECT Throttle',
      line: isZh
        ? '全局与单 IP 建连速率限制（令牌桶）'
        : 'Global & per-IP connection rate cap',
      action: isZh ? '拒绝突发建连 (0x97)' : 'Reject burst (CONNACK 0x97)',
    },
    {
      w: 588,
      tone: 'violet' as const,
      badge: 'L2',
      title: isZh ? '第 2 层 · PUBLISH 发包限流' : 'Layer 2 · PUBLISH Throttle',
      line: isZh
        ? '按 clientId 与 IP 限制消息数与字节速率'
        : 'Per-clientId & per-IP rate limits',
      action: isZh ? '超额消息限速 / 丢弃' : 'Delay or drop excess PUBLISH',
    },
    {
      w: 516,
      tone: 'amber' as const,
      badge: 'L3',
      title: isZh
        ? '第 3 层 · MQTT 5 Receive Maximum'
        : 'Layer 3 · MQTT 5 Receive Maximum',
      line: isZh
        ? '限制单会话在途 QoS 1 / QoS 2 报文上限'
        : 'Caps in-flight QoS 1 / 2 packets',
      action: isZh ? '暂停下发，等待 PUBACK' : 'Pause delivery until PUBACK',
    },
    {
      w: 444,
      tone: 'emerald' as const,
      badge: 'L4',
      title: isZh
        ? '第 4 层 · Netty 写缓冲背压'
        : 'Layer 4 · Netty Write Backpressure',
      line: isZh
        ? '监控通道高低水位线，防止内存堆积'
        : 'High/low channel watermark guard',
      action: isZh ? 'QoS 0 丢弃 · QoS 1/2 排队' : 'QoS 0 drop · QoS 1/2 queue',
    },
    {
      w: 372,
      tone: 'rose' as const,
      badge: 'L5',
      title: isZh
        ? '第 5 层 · 共享订阅慢消费者剔除'
        : 'Layer 5 · Slow-Consumer Eviction',
      line: isZh
        ? '连续滞后计次 strike ≥ 3 自动临时剔除'
        : 'Shared sub lagging member (strike ≥ 3)',
      action: isZh ? '剔除慢成员，保护组吞吐' : 'Evict strike ≥ 3, save group',
    },
  ];

  return (
    <DiagramFrame
      width={1040}
      height={546}
      title={
        isZh
          ? '五层限流与背压防护漏斗'
          : '5-Layer Rate Limiting & Backpressure Funnel'
      }
      subtitle={
        isZh
          ? '纵深防御：逐层削峰，保护 Broker CPU、内存与健康订阅者'
          : 'Defense-in-depth protecting broker CPU, memory, and healthy consumers from spikes'
      }
      legend={[
        {label: isZh ? '正常流转' : 'Healthy Flow', tone: 'emerald'},
        {label: isZh ? '触发限流 / 保护' : 'Throttle / Action', tone: 'rose', dashed: true},
      ]}
      ariaLabel={
        isZh ? 'JMQX 五层限流与背压防护漏斗图' : 'JMQX 5-layer rate limiting funnel diagram'
      }>
      {layers.map((layer, idx) => {
        const y = 90 + idx * 84;
        const x = cx - layer.w / 2;
        const rightEdge = x + layer.w;

        return (
          <g key={layer.badge}>
            <NodeCard
              x={x}
              y={y}
              w={layer.w}
              h={62}
              badge={layer.badge}
              title={layer.title}
              lines={[layer.line]}
              tone={layer.tone}
              titleSize={11.4}
              lineSize={9.4}
            />
            {idx < layers.length - 1 && (
              <Arrow x1={cx} y1={y + 62} x2={cx} y2={y + 82} tone="emerald" />
            )}
            <Arrow
              x1={rightEdge}
              y1={y + 31}
              x2={744}
              y2={y + 31}
              tone="rose"
              dashed
            />
            <NodeCard
              x={748}
              y={y + 9}
              w={264}
              h={44}
              title={layer.action}
              tone={layer.tone}
              accent="left"
              subtle
              titleSize={10.1}
            />
          </g>
        );
      })}

      {/* Bottom healthy arrival pill */}
      <Arrow x1={cx} y1={488} x2={cx} y2={508} tone="emerald" />
      <Pill
        x={cx}
        y={522}
        h={22}
        label={
          isZh
            ? '健康流量平稳抵达下游订阅者'
            : 'Healthy traffic reaches downstream smoothly'
        }
        tone="emerald"
        fontSize={9.8}
        centered
      />
    </DiagramFrame>
  );
}

/**
 * 8. Rule Engine Pipeline — Fast-Path Matching & Lazy JSON Eval
 */
function RuleEnginePipelineDiagram({isZh}: DiagramProps): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={412}
      title={
        isZh
          ? '规则引擎流水线 — 快速匹配与惰性求值'
          : 'Rule Engine Pipeline — Fast-Path Matching & Lazy Eval'
      }
      subtitle={
        isZh
          ? '无启用规则时零开销旁路；仅在主题命中后才解析 JSON 载荷'
          : 'Zero-overhead bypass when no rules are active; JSON parsing runs only after topic match'
      }
      legend={[
        {label: isZh ? '匹配主路径' : 'Hot Path', tone: 'emerald'},
        {label: isZh ? '零开销旁路' : 'Zero-Cost Skip', tone: 'neutral', dashed: true},
        {label: isZh ? '异步输出' : 'Async Sink', tone: 'rose'},
      ]}
      ariaLabel={
        isZh ? 'JMQX 规则引擎流水线图' : 'JMQX rule engine pipeline diagram'
      }>
      {/* Step 1: PUBLISH */}
      <NodeCard
        x={28}
        y={152}
        w={122}
        h={92}
        badge={isZh ? '事件' : 'Event'}
        title="PUBLISH"
        lines={['topic, QoS', 'raw payload']}
        tone="sky"
        monoLine
        titleSize={11.5}
        lineSize={9.2}
      />

      <Arrow x1={150} y1={198} x2={184} y2={198} tone="sky" />

      {/* Step 2: Any Enabled Rules? */}
      <NodeCard
        x={186}
        y={152}
        w={136}
        h={92}
        badge={isZh ? '闸门' : 'Gate'}
        title={isZh ? '有启用规则？' : 'Rules Active?'}
        lines={[
          isZh ? '原子布尔标志' : 'Atomic boolean',
          isZh ? 'O(1) 快速判断' : 'O(1) fast check',
        ]}
        tone="neutral"
        titleSize={11.2}
        lineSize={9.3}
      />

      {/* No -> Zero overhead skip */}
      <Arrow
        x1={254}
        y1={244}
        x2={254}
        y2={296}
        tone="neutral"
        dashed
        label={isZh ? '否' : 'No'}
        labelOffsetX={24}
      />
      <NodeCard
        x={158}
        y={298}
        w={192}
        h={62}
        title={isZh ? '零开销跳过' : 'Zero-Overhead Skip'}
        lines={[
          isZh ? '不解析 JSON、零额外分配' : 'No JSON parse, no allocation',
        ]}
        tone="neutral"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />

      <Arrow
        x1={322}
        y1={198}
        x2={358}
        y2={198}
        tone="emerald"
        label={isZh ? '是' : 'Yes'}
        labelOffsetY={-19}
      />

      {/* Step 3: 2-Tier Topic Match */}
      <GroupZone
        x={360}
        y={104}
        w={194}
        h={186}
        label={isZh ? '主题索引匹配' : 'Topic Match'}
        badge={isZh ? '两级' : '2-Tier'}
        tone="emerald"
      />
      <NodeCard
        x={376}
        y={142}
        w={162}
        h={58}
        title={isZh ? '一级 · 精确哈希' : 'Tier 1 · Exact Hash'}
        lines={[isZh ? 'O(1) Map 直查' : 'O(1) Map lookup']}
        tone="emerald"
        titleSize={10.6}
        lineSize={9.1}
      />
      <NodeCard
        x={376}
        y={214}
        w={162}
        h={58}
        title={isZh ? '二级 · 通配扫描' : 'Tier 2 · Wildcard'}
        lines={['+ / # topic filters']}
        tone="sky"
        monoLine
        titleSize={10.6}
        lineSize={9.1}
      />

      <Arrow x1={554} y1={198} x2={588} y2={198} tone="emerald" />

      {/* Step 4: Lazy JSON Eval */}
      <NodeCard
        x={590}
        y={152}
        w={130}
        h={92}
        badge="WHERE"
        title={isZh ? '惰性求值' : 'Lazy JSON Eval'}
        lines={[
          isZh ? '仅主题命中后' : 'Parse JSON only',
          isZh ? '按需解析 JSON' : 'on topic match',
        ]}
        tone="amber"
        titleSize={11.1}
        lineSize={9.2}
      />

      <Arrow x1={720} y1={198} x2={754} y2={198} tone="amber" />

      {/* Step 5: SELECT Projection */}
      <NodeCard
        x={756}
        y={152}
        w={124}
        h={92}
        badge="SELECT"
        title={isZh ? '字段投影' : 'Projection'}
        lines={[
          isZh ? '提取目标字段' : 'Shape fields &',
          isZh ? '与上下文元信息' : 'metadata',
        ]}
        tone="violet"
        titleSize={11.1}
        lineSize={9.2}
      />

      <Arrow x1={880} y1={198} x2={910} y2={198} tone="violet" />

      {/* Step 6: Non-blocking Micro-Batch Sinks */}
      <NodeCard
        x={912}
        y={152}
        w={100}
        h={92}
        badge={isZh ? '异步' : 'Async'}
        title={isZh ? '微批输出' : 'Sinks'}
        lines={[
          isZh ? '非阻塞' : 'Non-blocking',
          isZh ? '微批队列' : 'micro-batch',
        ]}
        tone="rose"
        titleSize={11}
        lineSize={9.1}
      />

      {/* Bottom performance note */}
      <NodeCard
        x={360}
        y={308}
        w={652}
        h={52}
        title={isZh ? '高性能设计要点' : 'Why It Stays Fast'}
        lines={[
          isZh
            ? '未命中主题的消息绝不解析 JSON，也不会接触下游 Sink 线程，确保 MQTT 转发主链路低延迟。'
            : 'Non-matching messages never parse JSON and never touch downstream sink threads.',
        ]}
        tone="emerald"
        accent="left"
        subtle
        titleSize={10.8}
        lineSize={9.4}
      />
    </DiagramFrame>
  );
}

/**
 * 9. Data Integration Flow — Bounded Queue + 5 Isolated Sink Targets
 */
function DataIntegrationFlowDiagram({isZh}: DiagramProps): ReactNode {
  const targets = [
    {
      y: 124,
      title: 'Kafka',
      line: isZh ? '高吞吐事件流' : 'High-throughput streams',
      tone: 'sky' as const,
    },
    {
      y: 184,
      title: 'RocketMQ',
      line: isZh ? '有序业务消息' : 'Ordered biz messaging',
      tone: 'amber' as const,
    },
    {
      y: 244,
      title: 'PostgreSQL / MySQL',
      line: isZh ? '批量 SQL 写入' : 'Batch SQL inserts',
      tone: 'emerald' as const,
    },
    {
      y: 304,
      title: 'HTTP Webhook',
      line: isZh ? 'REST 接口回调' : 'REST API callbacks',
      tone: 'violet' as const,
    },
    {
      y: 364,
      title: 'MQTT Republish',
      line: isZh ? '重发布至内部主题' : 'Re-emit to internal topic',
      tone: 'rose' as const,
    },
  ];

  return (
    <DiagramFrame
      width={1040}
      height={460}
      title={
        isZh
          ? '数据集成 — 有界异步微批分发'
          : 'Data Integration — Bounded Async Micro-Batch Dispatch'
      }
      subtitle={
        isZh
          ? '命中事件经有界队列缓冲，异步微批分发至 5 类相互隔离的下游目标'
          : 'Matched events are buffered and fanned out to 5 isolated target sinks without stalling MQTT'
      }
      legend={[
        {label: isZh ? '异步微批' : 'Async Batch', tone: 'emerald'},
        {label: isZh ? '满队列丢弃' : 'Overflow Drop', tone: 'rose', dashed: true},
      ]}
      ariaLabel={
        isZh
          ? 'JMQX 数据集成与 5 类下游目标分发图'
          : 'JMQX data integration bounded queue and 5 sink targets diagram'
      }>
      {/* Fault isolation callout */}
      <NodeCard
        x={28}
        y={96}
        w={378}
        h={58}
        title={isZh ? '故障隔离保障' : 'Fault Isolation Guarantee'}
        lines={[
          isZh
            ? '某个数据库或 Webhook 变慢时，不会拖垮其他 Sink 或主链路'
            : 'A slow DB or webhook only impacts its own sink worker',
        ]}
        tone="neutral"
        accent="left"
        subtle
        titleSize={10.8}
        lineSize={9.3}
      />

      {/* Event card */}
      <NodeCard
        x={28}
        y={202}
        w={156}
        h={94}
        badge={isZh ? '规则命中' : 'Rule Hit'}
        title="RuleActionEvent"
        lines={[
          isZh ? '投影后的载荷' : 'Projected payload',
          isZh ? '目标 Sink 列表' : 'sink target IDs',
        ]}
        tone="sky"
        titleSize={11.5}
        lineSize={9.3}
      />

      <Arrow x1={184} y1={249} x2={228} y2={249} tone="sky" />

      {/* Bounded queue */}
      <NodeCard
        x={230}
        y={190}
        w={176}
        h={118}
        badge={isZh ? '容量 8,192' : 'Cap 8,192'}
        title={isZh ? '有界内存队列' : 'Bounded Queue'}
        lines={[
          isZh ? '非阻塞 offer() 入队' : 'Non-blocking offer()',
          isZh ? '防止堆积打爆堆内存' : 'Protects broker heap',
        ]}
        tone="amber"
        titleSize={11.8}
        lineSize={9.4}
      />

      {/* Queue full -> Drop metric */}
      <Arrow
        x1={318}
        y1={308}
        x2={318}
        y2={358}
        tone="rose"
        dashed
        label={isZh ? '已满' : 'Full'}
        labelOffsetX={28}
      />
      <NodeCard
        x={230}
        y={360}
        w={176}
        h={58}
        title={isZh ? '丢弃并上报指标' : 'Drop + Metric'}
        lines={[isZh ? '绝不阻塞 MQTT 线程' : 'Never stalls MQTT I/O']}
        tone="rose"
        subtle
        titleSize={10.8}
        lineSize={9.2}
      />

      <Arrow x1={406} y1={249} x2={452} y2={249} tone="amber" />

      {/* Async Micro-Batch Workers */}
      <NodeCard
        x={454}
        y={190}
        w={188}
        h={118}
        badge={isZh ? '工作线程池' : 'Worker Pool'}
        title={isZh ? '异步微批执行器' : 'Micro-Batch Workers'}
        lines={[
          isZh ? '按批次聚合并投递' : 'Coalesces events per batch',
          isZh ? '单目标独立重试与隔离' : 'Per-sink retry & isolation',
        ]}
        tone="emerald"
        titleSize={11.4}
        lineSize={9.3}
      />

      {/* 5 Isolated Sink Targets */}
      <GroupZone
        x={716}
        y={86}
        w={296}
        h={346}
        label={isZh ? '5 类隔离下游目标' : '5 Isolated Sink Targets'}
        badge={isZh ? '相互独立' : 'Isolated'}
        tone="violet"
      />
      {targets.map((t) => (
        <g key={t.title}>
          <CurvedArrow
            d={`M 642 249 C 686 249, 690 ${t.y + 25}, 736 ${t.y + 25}`}
            tone={t.tone}
          />
          <NodeCard
            x={738}
            y={t.y}
            w={252}
            h={50}
            title={t.title}
            lines={[t.line]}
            tone={t.tone}
            accent="left"
            align="left"
            titleSize={11}
            lineSize={9.2}
          />
        </g>
      ))}
    </DiagramFrame>
  );
}

/**
 * 10. SPI Plugin Architecture — Zero-Dependency jmqx-spi Extension Model
 */
function SpiPluginArchitectureDiagram({isZh}: DiagramProps): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={412}
      title={
        isZh
          ? 'SPI 插件架构 — 零依赖可扩展设计'
          : 'SPI Plugin Architecture — Zero-Dependency Extension'
      }
      subtitle={
        isZh
          ? '将实现 jmqx-spi 契约的 JAR 放入类路径，通过 ServiceLoader 自动发现加载'
          : 'Drop a JAR implementing jmqx-spi into the classpath; loaded automatically via ServiceLoader'
      }
      legend={[
        {label: isZh ? '发现与绑定' : 'Discovery', tone: 'sky'},
        {label: isZh ? '扩展点分支' : 'Extension Points', tone: 'violet'},
      ]}
      ariaLabel={
        isZh ? 'JMQX SPI 插件架构图' : 'JMQX SPI plugin architecture diagram'
      }>
      {/* Custom Plugin JAR */}
      <NodeCard
        x={28}
        y={136}
        w={190}
        h={126}
        badge={isZh ? '用户插件' : 'Your JAR'}
        title={isZh ? '自定义插件 JAR' : 'Custom Plugin JAR'}
        lines={[
          'META-INF/services/*',
          isZh ? '实现 jmqx-spi 接口' : 'Implements SPI contract',
          isZh ? '零 Broker 核心耦合' : 'No core coupling',
        ]}
        tone="amber"
        monoLine
        titleSize={11.5}
        lineSize={9.2}
      />

      <Arrow
        x1={218}
        y1={199}
        x2={268}
        y2={199}
        tone="amber"
        label={isZh ? '扫描' : 'Scan'}
        labelOffsetY={-19}
      />

      {/* java.util.ServiceLoader */}
      <NodeCard
        x={270}
        y={144}
        w={178}
        h={110}
        badge={isZh ? 'JDK 标准' : 'JDK Standard'}
        title="ServiceLoader"
        lines={[
          'java.util.ServiceLoader',
          isZh ? '启动时自动发现加载' : 'Auto-loads at startup',
        ]}
        tone="sky"
        monoLine
        titleSize={11.8}
        lineSize={9.1}
      />

      <Arrow
        x1={448}
        y1={199}
        x2={496}
        y2={199}
        tone="sky"
        label={isZh ? '绑定' : 'Bind'}
        labelOffsetY={-19}
      />

      {/* jmqx-spi Contract */}
      <NodeCard
        x={498}
        y={130}
        w={192}
        h={138}
        badge={isZh ? '零依赖' : '0 Dependencies'}
        title="jmqx-spi"
        lines={[
          isZh ? '稳定公共接口契约' : 'Stable public API',
          isZh ? '轻量纯接口模块' : 'Lightweight JAR',
          isZh ? '遵循语义化版本' : 'Semantic versioning',
        ]}
        tone="emerald"
        titleSize={12.8}
        lineSize={9.5}
      />

      {/* Branch arrows */}
      <CurvedArrow
        d="M 690 182 C 722 182, 728 140, 758 140"
        tone="violet"
      />
      <CurvedArrow
        d="M 690 216 C 722 216, 728 258, 758 258"
        tone="rose"
      />

      {/* Branch 1: BrokerLifecycleHook */}
      <NodeCard
        x={760}
        y={88}
        w={252}
        h={104}
        badge={isZh ? '生命周期钩子' : 'Hook SPI'}
        title="BrokerLifecycleHook"
        lines={[
          'onConnect · onDisconnect',
          'onPublish · onSubscribe',
          isZh ? '审计日志、埋点、定制拦截' : 'Audit, metrics, custom hooks',
        ]}
        tone="violet"
        titleSize={11.6}
        lineSize={9.3}
      />

      {/* Branch 2: RuleSinkPlugin */}
      <NodeCard
        x={760}
        y={208}
        w={252}
        h={104}
        badge={isZh ? '规则引擎输出' : 'Sink SPI'}
        title="RuleSinkPlugin"
        lines={[
          isZh ? '自定义规则引擎 Sink' : 'Custom rule engine sinks',
          isZh ? '对接内部存储或消息中间件' : 'Target proprietary stores',
          isZh ? '无缝接入异步微批分发' : 'Joins async micro-batch pool',
        ]}
        tone="rose"
        titleSize={11.6}
        lineSize={9.3}
      />

      {/* Bottom strip */}
      <NodeCard
        x={28}
        y={338}
        w={984}
        h={48}
        title={
          isZh
            ? '编译插件仅需依赖 jmqx-spi，升级 JMQX 核心无需重新引入内部实现依赖。'
            : 'Compile plugins against jmqx-spi only — upgrade JMQX without pulling internal broker dependencies.'
        }
        tone="neutral"
        accent="left"
        subtle
        titleSize={10.4}
      />
    </DiagramFrame>
  );
}

export const FEATURES_DIAGRAMS: Record<string, React.ComponentType<DiagramProps>> = {
  'shared-subscription': SharedSubscriptionDiagram,
  'retained-message': RetainedMessageDiagram,
  'will-message-lwt': WillMessageLwtDiagram,
  'persistence-architecture': PersistenceArchitectureDiagram,
  'auth-pipeline': AuthPipelineDiagram,
  'acl-pipeline': AclPipelineDiagram,
  'rate-limit-layers': RateLimitLayersDiagram,
  'rule-engine-pipeline': RuleEnginePipelineDiagram,
  'data-integration-flow': DataIntegrationFlowDiagram,
  'spi-plugin-architecture': SpiPluginArchitectureDiagram,
};
