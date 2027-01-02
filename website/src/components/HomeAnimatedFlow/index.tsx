import React, {useEffect, useId, useState, type ReactNode} from 'react';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import styles from './HomeAnimatedFlow.module.css';

interface Scenario {
  id: 'fleet' | 'factory' | 'control';
  labelZh: string;
  labelEn: string;
  statusZh: string;
  statusEn: string;
  reverse: boolean;
  topics: [string, string, string];
  mobileTopics: [string, string, string];
  payload: string;
  activeLeft: number[];
  activeRight: number[];
}

const SCENARIOS: Scenario[] = [
  {
    id: 'fleet',
    labelZh: '车联网遥测',
    labelEn: 'Connected Fleet',
    statusZh: '实时接收 · 毫秒级分发',
    statusEn: 'Live ingress · Sub-10ms routing',
    reverse: false,
    topics: ['fleet/ev-01/gps', 'fleet/ev-08/battery', 'fleet/app/status'],
    mobileTopics: ['ev-01/gps', 'ev-08/battery', 'app/status'],
    payload: '{ "speed": 72, "soc": 84 }',
    activeLeft: [0, 1],
    activeRight: [0, 1],
  },
  {
    id: 'factory',
    labelZh: '工业告警',
    labelEn: 'Factory Alerts',
    statusZh: '规则筛选 · 自动触发告警',
    statusEn: 'SQL filtering · Instant alerts',
    reverse: false,
    topics: ['plant/line-1/temp', 'plant/line-2/press', 'ops/console/watch'],
    mobileTopics: ['line-1/temp', 'line-2/press', 'ops/watch'],
    payload: '{ "temp": 94.2, "level": "HIGH" }',
    activeLeft: [1],
    activeRight: [0, 2],
  },
  {
    id: 'control',
    labelZh: '远程指令',
    labelEn: 'Remote Control',
    statusZh: '双向通道 · 确认可达',
    statusEn: 'Two-way command · Reliable ACK',
    reverse: true,
    topics: ['car/ev-01/cmd', 'edge/gw-04/config', 'home/door-1/lock'],
    mobileTopics: ['ev-01/cmd', 'gw-04/cfg', 'door-1/lock'],
    payload: '{ "action": "UNLOCK", "qos": 1 }',
    activeLeft: [0, 2],
    activeRight: [0, 2],
  },
];

const LEFT_PATHS = [
  'M 244 82 C 325 82, 330 165, 412 165',
  'M 244 176 L 412 176',
  'M 244 270 C 325 270, 330 187, 412 187',
];

const RIGHT_PATHS = [
  'M 628 165 C 710 165, 715 82, 796 82',
  'M 628 176 L 796 176',
  'M 628 187 C 710 187, 715 270, 796 270',
];

const MOBILE_TOP_PATHS = [
  'M 66 92 C 66 144, 148 140, 148 194',
  'M 180 92 L 180 194',
  'M 294 92 C 294 144, 212 140, 212 194',
];

const MOBILE_BOTTOM_PATHS = [
  'M 148 306 C 148 356, 66 352, 66 404',
  'M 180 306 L 180 404',
  'M 212 306 C 212 356, 294 352, 294 404',
];

const FONT_SANS =
  "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', sans-serif";
const FONT_MONO =
  "ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', monospace";

export default function HomeAnimatedFlow(): ReactNode {
  const {i18n} = useDocusaurusContext();
  const isZh = i18n.currentLocale === 'zh-Hans';
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '');

  const [scenarioIdx, setScenarioIdx] = useState(0);
  const [playing, setPlaying] = useState(true);

  useEffect(() => {
    if (typeof window === 'undefined' || !window.matchMedia) {
      return;
    }
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    if (mq.matches) {
      setPlaying(false);
    }
    const onChange = (event: MediaQueryListEvent) => {
      setPlaying(!event.matches);
    };
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  const scenario = SCENARIOS[scenarioIdx];

  const leftNodes = isZh
    ? [
        {title: '智能网联汽车', sub: scenario.topics[0]},
        {title: '工业传感器', sub: scenario.topics[1]},
        {title: 'App 与边缘网关', sub: scenario.topics[2]},
      ]
    : [
        {title: 'Connected Vehicles', sub: scenario.topics[0]},
        {title: 'Industrial Sensors', sub: scenario.topics[1]},
        {title: 'Apps & Gateways', sub: scenario.topics[2]},
      ];

  const rightNodes = isZh
    ? [
        {title: '实时监控大盘', sub: 'WebSocket · 毫秒刷新'},
        {title: '数据库 / Kafka', sub: 'PostgreSQL · 异步落库'},
        {title: '告警与业务服务', sub: 'Webhook · Java 插件'},
      ]
    : [
        {title: 'Live Dashboards', sub: 'WebSocket · Real-time'},
        {title: 'Databases & Kafka', sub: 'PostgreSQL · Async sink'},
        {title: 'Alerts & Services', sub: 'Webhook · Java plugins'},
      ];

  const mobileTopNodes = isZh
    ? [
        {title: '智能汽车', sub: scenario.mobileTopics[0]},
        {title: '工业传感', sub: scenario.mobileTopics[1]},
        {title: 'App 网关', sub: scenario.mobileTopics[2]},
      ]
    : [
        {title: 'Vehicles', sub: scenario.mobileTopics[0]},
        {title: 'Sensors', sub: scenario.mobileTopics[1]},
        {title: 'Gateways', sub: scenario.mobileTopics[2]},
      ];

  const mobileBottomNodes = isZh
    ? [
        {title: '实时大盘', sub: 'WebSocket'},
        {title: '库 / Kafka', sub: '异步落库'},
        {title: '告警服务', sub: 'Webhook'},
      ]
    : [
        {title: 'Dashboards', sub: 'WebSocket'},
        {title: 'DB & Kafka', sub: 'Async sink'},
        {title: 'Alerting', sub: 'Webhook'},
      ];

  const stripItems = isZh
    ? ['纯 Java 架构', '零外部依赖', 'MQTT 3.1.1 / 5.0', 'Apache 2.0 开源']
    : ['Pure Java Stack', 'Zero External DB', 'MQTT 3.1.1 / 5.0', 'Apache 2.0 OSS'];

  const flowClass = playing
    ? scenario.reverse
      ? styles.flowLineReverse
      : styles.flowLine
    : `${scenario.reverse ? styles.flowLineReverse : styles.flowLine} ${styles.flowPaused}`;

  return (
    <div className={styles.showcase}>
      <div className={styles.toolbar}>
        <div className={styles.tabs} role="tablist" aria-label={isZh ? '消息流场景' : 'Flow scenario'}>
          {SCENARIOS.map((item, idx) => (
            <button
              key={item.id}
              type="button"
              role="tab"
              aria-selected={idx === scenarioIdx}
              className={`${styles.tab} ${idx === scenarioIdx ? styles.tabActive : ''}`}
              onClick={() => setScenarioIdx(idx)}>
              {isZh ? item.labelZh : item.labelEn}
            </button>
          ))}
        </div>
        <div className={styles.controls}>
          <span className={styles.liveBadge}>
            <span className={`${styles.liveDot} ${playing ? styles.liveDotActive : ''}`} />
            <span>{playing ? (isZh ? '实时演示' : 'Live') : isZh ? '已暂停' : 'Paused'}</span>
          </span>
          <button
            type="button"
            className={styles.playBtn}
            onClick={() => setPlaying((prev) => !prev)}>
            {playing ? (isZh ? '暂停' : 'Pause') : isZh ? '播放' : 'Play'}
          </button>
        </div>
      </div>

      <div className={styles.stage}>
        <svg
          xmlns="http://www.w3.org/2000/svg"
          viewBox="0 0 1040 352"
          className={styles.svgDesktop}
          role="img"
          aria-label={isZh ? 'JMQX 实时消息流演示动画' : 'JMQX live message flow animation'}>
          <defs>
            {LEFT_PATHS.map((d, i) => (
              <path key={`lp-${i}`} id={`lp-${uid}-${i}`} d={d} />
            ))}
            {RIGHT_PATHS.map((d, i) => (
              <path key={`rp-${i}`} id={`rp-${uid}-${i}`} d={d} />
            ))}
          </defs>

          {/* Column labels */}
          <text x="136" y="28" textAnchor="middle" fontSize="11" fontWeight="600" fill="var(--diag-text-subtle)" fontFamily={FONT_SANS}>
            {isZh ? '终端设备与客户端' : 'DEVICES & CLIENTS'}
          </text>
          <text x="520" y="28" textAnchor="middle" fontSize="11" fontWeight="600" fill="var(--diag-text-subtle)" fontFamily={FONT_SANS}>
            {isZh ? '消息枢纽' : 'MESSAGING HUB'}
          </text>
          <text x="904" y="28" textAnchor="middle" fontSize="11" fontWeight="600" fill="var(--diag-text-subtle)" fontFamily={FONT_SANS}>
            {isZh ? '业务系统与存储' : 'BUSINESS SYSTEMS'}
          </text>

          {/* Connector base lines + animated flow overlay */}
          {LEFT_PATHS.map((d, i) => {
            const active = scenario.activeLeft.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`lconn-${i}`}>
                <path d={d} fill="none" stroke="var(--diag-border)" strokeWidth="1.5" />
                {active && (
                  <path
                    d={d}
                    fill="none"
                    stroke={color}
                    strokeWidth="1.6"
                    strokeOpacity="0.6"
                    className={flowClass}
                  />
                )}
                {playing && active && (
                  <circle cx="-20" cy="-20" r="4.2" fill={color}>
                    <animateMotion
                      dur={`${2.1 + i * 0.25}s`}
                      repeatCount="indefinite"
                      keyPoints={scenario.reverse ? '1;0' : '0;1'}
                      keyTimes="0;1">
                      <mpath href={`#lp-${uid}-${i}`} />
                    </animateMotion>
                  </circle>
                )}
              </g>
            );
          })}

          {RIGHT_PATHS.map((d, i) => {
            const active = scenario.activeRight.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`rconn-${i}`}>
                <path d={d} fill="none" stroke="var(--diag-border)" strokeWidth="1.5" />
                {active && (
                  <path
                    d={d}
                    fill="none"
                    stroke={color}
                    strokeWidth="1.6"
                    strokeOpacity="0.6"
                    className={flowClass}
                  />
                )}
                {playing && active && (
                  <circle cx="-20" cy="-20" r="4.2" fill={color}>
                    <animateMotion
                      dur={`${2.1 + i * 0.22}s`}
                      begin={`${0.4 + i * 0.2}s`}
                      repeatCount="indefinite"
                      keyPoints={scenario.reverse ? '1;0' : '0;1'}
                      keyTimes="0;1">
                      <mpath href={`#rp-${uid}-${i}`} />
                    </animateMotion>
                  </circle>
                )}
              </g>
            );
          })}

          {/* Left device cards */}
          {leftNodes.map((node, i) => {
            const y = 46 + i * 94;
            const active = scenario.activeLeft.includes(i);
            return (
              <g key={`lnode-${i}`}>
                <rect
                  x="28"
                  y={y}
                  width="216"
                  height="72"
                  rx="10"
                  fill="var(--diag-card)"
                  stroke={
                    active
                      ? scenario.reverse
                        ? 'var(--diag-sky)'
                        : 'var(--diag-emerald)'
                      : 'var(--diag-card-border)'
                  }
                  strokeOpacity={active ? 0.55 : 1}
                  strokeWidth="1"
                />
                <circle
                  cx="48"
                  cy={y + 28}
                  r="4"
                  fill={
                    active
                      ? scenario.reverse
                        ? 'var(--diag-sky)'
                        : 'var(--diag-emerald)'
                      : 'var(--diag-line)'
                  }
                />
                <text x="60" y={y + 32} fontSize="13" fontWeight="700" fill="var(--diag-text)" fontFamily={FONT_SANS}>
                  {node.title}
                </text>
                <text x="44" y={y + 54} fontSize="10.5" fill="var(--diag-text-subtle)" fontFamily={FONT_MONO}>
                  {node.sub}
                </text>
              </g>
            );
          })}

          {/* Center JMQX Hub */}
          <g>
            {playing && (
              <rect
                x="412"
                y="108"
                width="216"
                height="136"
                rx="14"
                fill="none"
                stroke={scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)'}
                strokeWidth="1.5"
                className={styles.hubRing}
              />
            )}
            <rect
              x="412"
              y="108"
              width="216"
              height="136"
              rx="14"
              fill="var(--diag-card)"
              stroke={scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)'}
              strokeOpacity="0.65"
              strokeWidth="1.5"
            />
            <text
              x="520"
              y="156"
              textAnchor="middle"
              fontSize="26"
              fontWeight="800"
              letterSpacing="-0.8"
              fill="var(--diag-text)"
              fontFamily={FONT_SANS}>
              JMQX
            </text>
            <text
              x="520"
              y="182"
              textAnchor="middle"
              fontSize="11.2"
              fontWeight="500"
              fill="var(--diag-text-muted)"
              fontFamily={FONT_SANS}>
              {isZh ? scenario.statusZh : scenario.statusEn}
            </text>
            <rect
              x="440"
              y="198"
              width="160"
              height="26"
              rx="13"
              fill={scenario.reverse ? 'var(--diag-sky-soft)' : 'var(--diag-emerald-soft)'}
            />
            <text
              x="520"
              y="215"
              textAnchor="middle"
              fontSize="9.8"
              fontWeight="600"
              fill={scenario.reverse ? 'var(--diag-sky-text)' : 'var(--diag-emerald-text)'}
              fontFamily={FONT_MONO}>
              {scenario.reverse ? '← CMD / ACK' : 'PUB → ROUTE → SUB'}
            </text>
          </g>

          {/* Right business system cards */}
          {rightNodes.map((node, i) => {
            const y = 46 + i * 94;
            const active = scenario.activeRight.includes(i);
            return (
              <g key={`rnode-${i}`}>
                <rect
                  x="796"
                  y={y}
                  width="216"
                  height="72"
                  rx="10"
                  fill="var(--diag-card)"
                  stroke={
                    active
                      ? scenario.reverse
                        ? 'var(--diag-sky)'
                        : 'var(--diag-emerald)'
                      : 'var(--diag-card-border)'
                  }
                  strokeOpacity={active ? 0.55 : 1}
                  strokeWidth="1"
                />
                <circle
                  cx="816"
                  cy={y + 28}
                  r="4"
                  fill={
                    active
                      ? scenario.reverse
                        ? 'var(--diag-sky)'
                        : 'var(--diag-emerald)'
                      : 'var(--diag-line)'
                  }
                />
                <text x="828" y={y + 32} fontSize="13" fontWeight="700" fill="var(--diag-text)" fontFamily={FONT_SANS}>
                  {node.title}
                </text>
                <text x="812" y={y + 54} fontSize="10.5" fill="var(--diag-text-subtle)" fontFamily={FONT_SANS}>
                  {node.sub}
                </text>
              </g>
            );
          })}

          {/* Subtle payload preview pill at bottom center */}
          <rect
            x="384"
            y="296"
            width="272"
            height="32"
            rx="16"
            fill="var(--diag-card)"
            stroke="var(--diag-card-border)"
            strokeWidth="1"
          />
          <text
            x="520"
            y="316"
            textAnchor="middle"
            fontSize="10.6"
            fill="var(--diag-text-muted)"
            fontFamily={FONT_MONO}>
            {scenario.payload}
          </text>
        </svg>

        <svg
          xmlns="http://www.w3.org/2000/svg"
          viewBox="0 0 360 548"
          className={styles.svgMobile}
          role="img"
          aria-label={isZh ? 'JMQX 实时消息流演示动画' : 'JMQX live message flow animation'}>
          <defs>
            {MOBILE_TOP_PATHS.map((d, i) => (
              <path key={`mtp-${i}`} id={`mtp-${uid}-${i}`} d={d} />
            ))}
            {MOBILE_BOTTOM_PATHS.map((d, i) => (
              <path key={`mbp-${i}`} id={`mbp-${uid}-${i}`} d={d} />
            ))}
          </defs>

          <text
            x="180"
            y="18"
            textAnchor="middle"
            fontSize="10.5"
            fontWeight="600"
            fill="var(--diag-text-subtle)"
            fontFamily={FONT_SANS}>
            {isZh ? '终端设备与客户端' : 'DEVICES & CLIENTS'}
          </text>

          {/* Top connectors */}
          {MOBILE_TOP_PATHS.map((d, i) => {
            const active = scenario.activeLeft.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`mtconn-${i}`}>
                <path d={d} fill="none" stroke="var(--diag-border)" strokeWidth="1.5" />
                {active && (
                  <path
                    d={d}
                    fill="none"
                    stroke={color}
                    strokeWidth="1.6"
                    strokeOpacity="0.6"
                    className={flowClass}
                  />
                )}
                {playing && active && (
                  <circle cx="-20" cy="-20" r="3.8" fill={color}>
                    <animateMotion
                      dur={`${2.1 + i * 0.25}s`}
                      repeatCount="indefinite"
                      keyPoints={scenario.reverse ? '1;0' : '0;1'}
                      keyTimes="0;1">
                      <mpath href={`#mtp-${uid}-${i}`} />
                    </animateMotion>
                  </circle>
                )}
              </g>
            );
          })}

          {/* Bottom connectors */}
          {MOBILE_BOTTOM_PATHS.map((d, i) => {
            const active = scenario.activeRight.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`mbconn-${i}`}>
                <path d={d} fill="none" stroke="var(--diag-border)" strokeWidth="1.5" />
                {active && (
                  <path
                    d={d}
                    fill="none"
                    stroke={color}
                    strokeWidth="1.6"
                    strokeOpacity="0.6"
                    className={flowClass}
                  />
                )}
                {playing && active && (
                  <circle cx="-20" cy="-20" r="3.8" fill={color}>
                    <animateMotion
                      dur={`${2.1 + i * 0.22}s`}
                      begin={`${0.4 + i * 0.2}s`}
                      repeatCount="indefinite"
                      keyPoints={scenario.reverse ? '1;0' : '0;1'}
                      keyTimes="0;1">
                      <mpath href={`#mbp-${uid}-${i}`} />
                    </animateMotion>
                  </circle>
                )}
              </g>
            );
          })}

          {/* Top device cards */}
          {mobileTopNodes.map((node, i) => {
            const x = 14 + i * 114;
            const active = scenario.activeLeft.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`mtnode-${i}`}>
                <rect
                  x={x}
                  y="28"
                  width="104"
                  height="64"
                  rx="10"
                  fill="var(--diag-card)"
                  stroke={active ? color : 'var(--diag-card-border)'}
                  strokeOpacity={active ? 0.6 : 1}
                  strokeWidth="1"
                />
                <circle
                  cx={x + 14}
                  cy="48"
                  r="3.2"
                  fill={active ? color : 'var(--diag-line)'}
                />
                <text
                  x={x + 22}
                  y="52"
                  fontSize="11.5"
                  fontWeight="700"
                  fill="var(--diag-text)"
                  fontFamily={FONT_SANS}>
                  {node.title}
                </text>
                <text
                  x={x + 52}
                  y="74"
                  textAnchor="middle"
                  fontSize="9.2"
                  fill="var(--diag-text-subtle)"
                  fontFamily={FONT_MONO}>
                  {node.sub}
                </text>
              </g>
            );
          })}

          {/* Center JMQX Hub */}
          <g>
            {playing && (
              <rect
                x="64"
                y="194"
                width="232"
                height="112"
                rx="14"
                fill="none"
                stroke={scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)'}
                strokeWidth="1.5"
                className={styles.hubRing}
              />
            )}
            <rect
              x="64"
              y="194"
              width="232"
              height="112"
              rx="14"
              fill="var(--diag-card)"
              stroke={scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)'}
              strokeOpacity="0.65"
              strokeWidth="1.5"
            />
            <text
              x="180"
              y="233"
              textAnchor="middle"
              fontSize="24"
              fontWeight="800"
              letterSpacing="-0.7"
              fill="var(--diag-text)"
              fontFamily={FONT_SANS}>
              JMQX
            </text>
            <text
              x="180"
              y="256"
              textAnchor="middle"
              fontSize="10.8"
              fontWeight="500"
              fill="var(--diag-text-muted)"
              fontFamily={FONT_SANS}>
              {isZh ? scenario.statusZh : scenario.statusEn}
            </text>
            <rect
              x="98"
              y="269"
              width="164"
              height="24"
              rx="12"
              fill={scenario.reverse ? 'var(--diag-sky-soft)' : 'var(--diag-emerald-soft)'}
            />
            <text
              x="180"
              y="285"
              textAnchor="middle"
              fontSize="9.5"
              fontWeight="600"
              fill={scenario.reverse ? 'var(--diag-sky-text)' : 'var(--diag-emerald-text)'}
              fontFamily={FONT_MONO}>
              {scenario.reverse ? '↑ CMD / ACK ↑' : 'PUB ↓ ROUTE ↓ SUB'}
            </text>
          </g>

          {/* Bottom business system cards */}
          {mobileBottomNodes.map((node, i) => {
            const x = 14 + i * 114;
            const active = scenario.activeRight.includes(i);
            const color = scenario.reverse ? 'var(--diag-sky)' : 'var(--diag-emerald)';
            return (
              <g key={`mbnode-${i}`}>
                <rect
                  x={x}
                  y="404"
                  width="104"
                  height="64"
                  rx="10"
                  fill="var(--diag-card)"
                  stroke={active ? color : 'var(--diag-card-border)'}
                  strokeOpacity={active ? 0.6 : 1}
                  strokeWidth="1"
                />
                <circle
                  cx={x + 14}
                  cy="424"
                  r="3.2"
                  fill={active ? color : 'var(--diag-line)'}
                />
                <text
                  x={x + 22}
                  y="428"
                  fontSize="11.5"
                  fontWeight="700"
                  fill="var(--diag-text)"
                  fontFamily={FONT_SANS}>
                  {node.title}
                </text>
                <text
                  x={x + 52}
                  y="450"
                  textAnchor="middle"
                  fontSize="9.5"
                  fill="var(--diag-text-subtle)"
                  fontFamily={FONT_SANS}>
                  {node.sub}
                </text>
              </g>
            );
          })}

          <text
            x="180"
            y="486"
            textAnchor="middle"
            fontSize="10.5"
            fontWeight="600"
            fill="var(--diag-text-subtle)"
            fontFamily={FONT_SANS}>
            {isZh ? '业务系统与存储' : 'BUSINESS SYSTEMS'}
          </text>

          <rect
            x="36"
            y="502"
            width="288"
            height="32"
            rx="16"
            fill="var(--diag-card)"
            stroke="var(--diag-card-border)"
            strokeWidth="1"
          />
          <text
            x="180"
            y="522"
            textAnchor="middle"
            fontSize="10.2"
            fill="var(--diag-text-muted)"
            fontFamily={FONT_MONO}>
            {scenario.payload}
          </text>
        </svg>
      </div>

      <div className={styles.strip}>
        {stripItems.map((label) => (
          <div key={label} className={styles.stripItem}>
            <span className={styles.stripDot} />
            <span>{label}</span>
          </div>
        ))}
      </div>
    </div>
  );
}
