import React, {type ReactNode} from 'react';
import {
  Arrow,
  DiagramFrame,
  FONT_SANS,
  GroupZone,
  NodeCard,
  Pill,
} from '../primitives';

export function ClientReconnectFlow({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={418}
      title={isZh ? '客户端智能重连决策树' : 'Smart Client Reconnect Flow'}
      subtitle={
        isZh
          ? '根据 MQTT 5.0 DISCONNECT 原因码选择退避策略，避免互踢与重连风暴'
          : 'Branch on the MQTT 5.0 DISCONNECT reason code to avoid loops and reconnect storms'
      }>
      {/* Start Event */}
      <NodeCard
        x={28}
        y={120}
        w={164}
        h={80}
        badge={isZh ? '触发事件' : 'EVENT'}
        title={isZh ? '断线 / 异常' : 'Disconnect / Err'}
        lines={[isZh ? '读取断开原因码' : 'Read reason code']}
        tone="neutral"
        titleSize={11.8}
        lineSize={10}
      />

      {/* Check 1: 0x8E */}
      <NodeCard
        x={236}
        y={112}
        w={230}
        h={96}
        badge={isZh ? '判断 1' : 'CHECK 1'}
        title={isZh ? '原因码 == 0x8E?' : 'Reason == 0x8E?'}
        lines={[isZh ? '会话被新连接接管' : 'Session Taken Over']}
        tone="rose"
        titleSize={12}
        lineSize={10.2}
      />

      {/* Check 1 YES -> Long Backoff */}
      <NodeCard
        x={236}
        y={266}
        w={230}
        h={108}
        badge={isZh ? '防止互踢' : 'STOP LOOP'}
        title={isZh ? '告警并长退避' : 'Alert & Backoff'}
        lines={[
          isZh ? '排查重复 clientId' : 'Check duplicate clientId',
          isZh ? '退避 60s + 随机抖动' : 'Wait 60s + jitter',
          isZh ? '避免无限互相踢线' : 'Avoid takeover loop',
        ]}
        tone="rose"
        titleSize={11.8}
        lineSize={10}
      />

      {/* Check 2: 0x8B */}
      <NodeCard
        x={522}
        y={112}
        w={230}
        h={96}
        badge={isZh ? '判断 2' : 'CHECK 2'}
        title={isZh ? '原因码 == 0x8B?' : 'Reason == 0x8B?'}
        lines={[isZh ? '节点正在排空升级' : 'Server Draining']}
        tone="amber"
        titleSize={12}
        lineSize={10.2}
      />

      {/* Check 2 YES -> Fast Reconnect */}
      <NodeCard
        x={522}
        y={266}
        w={230}
        h={108}
        badge={isZh ? '快速切流' : 'FAST FAILOVER'}
        title={isZh ? '快速重连切换' : 'Fast Reconnect'}
        lines={[
          isZh ? '等待 1–3s + 随机抖动' : 'Wait 1–3s + jitter',
          isZh ? '打散集群重连波峰' : 'Spread reconnect spike',
          isZh ? '切换至健康节点' : 'Land on healthy node',
        ]}
        tone="amber"
        titleSize={11.8}
        lineSize={10}
      />

      {/* Check 2 NO -> Exponential Backoff */}
      <NodeCard
        x={808}
        y={106}
        w={204}
        h={108}
        badge={isZh ? '通用策略' : 'DEFAULT'}
        title={isZh ? '指数退避重连' : 'Exp. Backoff'}
        lines={[
          '1s → 2s → 4s → ...',
          isZh ? '上限 60s + 随机抖动' : 'Cap 60s + jitter',
          isZh ? '稳定后重置退避' : 'Reset once healthy',
        ]}
        tone="emerald"
        titleSize={11.8}
        lineSize={10}
      />

      {/* Arrows */}
      <Arrow x1={192} y1={160} x2={232} y2={160} tone="neutral" />
      <Arrow
        x1={351}
        y1={208}
        x2={351}
        y2={262}
        tone="rose"
        label={isZh ? '是' : 'Yes'}
      />
      <Arrow
        x1={466}
        y1={160}
        x2={518}
        y2={160}
        tone="sky"
        label={isZh ? '否' : 'No'}
        labelOffsetY={-16}
      />
      <Arrow
        x1={637}
        y1={208}
        x2={637}
        y2={262}
        tone="amber"
        label={isZh ? '是' : 'Yes'}
      />
      <Arrow
        x1={752}
        y1={160}
        x2={804}
        y2={160}
        tone="emerald"
        label={isZh ? '否' : 'No'}
        labelOffsetY={-16}
      />

      {/* Footer tip */}
      <text
        x={520}
        y={400}
        fontFamily={FONT_SANS}
        fontSize="10.4"
        fontWeight="500"
        fill="var(--diag-text-subtle)"
        textAnchor="middle">
        {isZh
          ? '提示：所有重连间隔均应叠加随机抖动（如 ±20%），防止节点恢复时发生“惊群”重连风暴。'
          : 'Tip: Always add random jitter (e.g. ±20%) to prevent thundering-herd reconnect storms.'}
      </text>
    </DiagramFrame>
  );
}

export function MavenModuleGraph({isZh}: {isZh: boolean}): ReactNode {
  return (
    <DiagramFrame
      width={1040}
      height={582}
      title={isZh ? 'Maven 10 模块分层依赖架构' : 'Maven 10-Module Dependency Layers'}
      subtitle={
        isZh
          ? '严格单向分层，零循环依赖，方便按模块阅读、扩展与测试'
          : 'Strict one-way layering with zero circular dependencies across all 10 Maven modules'
      }>
      {/* Layer 1 */}
      <GroupZone
        x={28}
        y={86}
        w={984}
        h={94}
        label={isZh ? '第 1 层 · 基础契约与工具' : 'Layer 1 · Foundation & Contracts'}
        tone="neutral"
      />
      <NodeCard
        x={202}
        y={118}
        w={288}
        h={50}
        title="jmqx-spi"
        lines={[isZh ? '扩展点接口与插件契约' : 'Extension contracts & SPI']}
        tone="neutral"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />
      <NodeCard
        x={550}
        y={118}
        w={288}
        h={50}
        title="jmqx-common"
        lines={[isZh ? '通用模型、工具与配置' : 'Shared models & utilities']}
        tone="neutral"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />

      {/* Arrow 1 -> 2 */}
      <Arrow x1={520} y1={180} x2={520} y2={208} tone="sky" />
      <Pill
        x={534}
        y={186}
        h={18}
        label={isZh ? '提供基础契约' : 'foundation APIs'}
        tone="sky"
        fontSize={9}
      />

      {/* Layer 2 */}
      <GroupZone
        x={28}
        y={212}
        w={984}
        h={94}
        label={isZh ? '第 2 层 · 协议、规则、插件与集群' : 'Layer 2 · Protocol, Rules, Plugins & Cluster'}
        tone="sky"
      />
      <NodeCard
        x={48}
        y={244}
        w={218}
        h={50}
        title="jmqx-protocol"
        lines={['MQTT 3.1.1 / 5.0']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.8}
      />
      <NodeCard
        x={290}
        y={244}
        w={218}
        h={50}
        title="jmqx-rule"
        lines={[isZh ? 'SQL 规则与桥接器' : 'SQL engine & sinks']}
        tone="amber"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.8}
      />
      <NodeCard
        x={532}
        y={244}
        w={218}
        h={50}
        title="jmqx-plugin"
        lines={[isZh ? '插件加载与生命周期' : 'Plugin lifecycle']}
        tone="violet"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.8}
      />
      <NodeCard
        x={774}
        y={244}
        w={218}
        h={50}
        title="jmqx-cluster"
        lines={[isZh ? 'Raft 共识与复制' : 'Raft & replication']}
        tone="sky"
        accent="left"
        align="left"
        titleSize={11.8}
        lineSize={9.8}
      />

      {/* Arrow 2 -> 3 */}
      <Arrow x1={520} y1={306} x2={520} y2={334} tone="emerald" />
      <Pill
        x={534}
        y={312}
        h={18}
        label={isZh ? '装配核心能力' : 'domain modules'}
        tone="emerald"
        fontSize={9}
      />

      {/* Layer 3 */}
      <GroupZone
        x={28}
        y={338}
        w={984}
        h={94}
        label={isZh ? '第 3 层 · 核心引擎与网络传输' : 'Layer 3 · Core Engine & Transport'}
        tone="emerald"
      />
      <NodeCard
        x={202}
        y={370}
        w={288}
        h={50}
        title="jmqx-core"
        lines={[isZh ? '主题路由、会话与存储' : 'Routing, sessions & storage']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />
      <NodeCard
        x={550}
        y={370}
        w={288}
        h={50}
        title="jmqx-transport"
        lines={[isZh ? 'Netty、TLS 与 WebSocket' : 'Netty, TLS & WebSocket']}
        tone="emerald"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />

      {/* Arrow 3 -> 4 */}
      <Arrow x1={520} y1={432} x2={520} y2={460} tone="violet" />
      <Pill
        x={534}
        y={438}
        h={18}
        label={isZh ? '打包与基准测试' : 'runtime & bench'}
        tone="violet"
        fontSize={9}
      />

      {/* Layer 4 */}
      <GroupZone
        x={28}
        y={464}
        w={984}
        h={94}
        label={isZh ? '第 4 层 · 运行入口与压测工具' : 'Layer 4 · Runtime & Benchmark'}
        tone="violet"
      />
      <NodeCard
        x={202}
        y={496}
        w={288}
        h={50}
        title="jmqx-app"
        lines={[isZh ? '可启动 Fat JAR 主入口' : 'Bootable Fat JAR app']}
        tone="violet"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />
      <NodeCard
        x={550}
        y={496}
        w={288}
        h={50}
        title="jmqx-bench"
        lines={[isZh ? '负载压测与性能基准' : 'Load & perf benchmarks']}
        tone="amber"
        accent="left"
        align="left"
        titleSize={12}
        lineSize={9.8}
      />
    </DiagramFrame>
  );
}

export const BEST_PRACTICES_DIAGRAMS: Record<string, React.ComponentType<{isZh: boolean}>> = {
  'client-reconnect-flow': ClientReconnectFlow,
  'maven-module-graph': MavenModuleGraph,
};
