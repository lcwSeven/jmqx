import React, {createContext, useContext, useId, type ReactNode} from 'react';
import useDocusaurusContext from '@docusaurus/useDocusaurusContext';
import styles from './DocDiagram.module.css';

export type Tone = 'emerald' | 'sky' | 'violet' | 'amber' | 'rose' | 'neutral';

export const TONE_COLOR: Record<Tone, {main: string; soft: string; text: string}> = {
  emerald: {
    main: 'var(--diag-emerald)',
    soft: 'var(--diag-emerald-soft)',
    text: 'var(--diag-emerald-text)',
  },
  sky: {
    main: 'var(--diag-sky)',
    soft: 'var(--diag-sky-soft)',
    text: 'var(--diag-sky-text)',
  },
  violet: {
    main: 'var(--diag-violet)',
    soft: 'var(--diag-violet-soft)',
    text: 'var(--diag-violet-text)',
  },
  amber: {
    main: 'var(--diag-amber)',
    soft: 'var(--diag-amber-soft)',
    text: 'var(--diag-amber-text)',
  },
  rose: {
    main: 'var(--diag-rose)',
    soft: 'var(--diag-rose-soft)',
    text: 'var(--diag-rose-text)',
  },
  neutral: {
    main: 'var(--diag-neutral)',
    soft: 'var(--diag-neutral-soft)',
    text: 'var(--diag-neutral-text)',
  },
};

export const FONT_SANS =
  "-apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC', 'Hiragino Sans GB', 'Microsoft YaHei', Helvetica, Arial, sans-serif";
export const FONT_MONO =
  "ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', monospace";

const DiagramUidContext = createContext<string>('diag');

export function useDiagramUid(): string {
  return useContext(DiagramUidContext);
}

function estimateWidth(text: string, fontSize: number): number {
  let width = 0;
  for (const ch of text) {
    width += ch.charCodeAt(0) > 127 ? fontSize * 1.12 : fontSize * 0.62;
  }
  return Math.ceil(width);
}

export interface LegendItem {
  label: string;
  tone: Tone;
  dashed?: boolean;
}

export interface DiagramFrameProps {
  width?: number;
  height: number;
  title: string;
  subtitle?: string;
  legend?: LegendItem[];
  caption?: string;
  ariaLabel?: string;
  children: ReactNode;
}

export function DiagramFrame({
  width = 1040,
  height,
  title,
  subtitle,
  legend,
  caption,
  ariaLabel,
  children,
}: DiagramFrameProps): ReactNode {
  const rawId = useId();
  const uid = rawId.replace(/[^a-zA-Z0-9_-]/g, '');
  const titleId = `title-${uid}`;
  const {i18n} = useDocusaurusContext();
  const isZh = i18n.currentLocale === 'zh-Hans';

  // Precompute legend positions right-to-left using CJK-safe width estimates + generous gaps.
  const legendLayout = (() => {
    if (!legend || legend.length === 0) {
      return [];
    }
    const items: Array<{item: LegendItem; x: number}> = [];
    let cursor = width - 28;
    for (let i = legend.length - 1; i >= 0; i -= 1) {
      const item = legend[i];
      const itemWidth = 24 + estimateWidth(item.label, 10.8);
      cursor -= itemWidth;
      items.push({item, x: cursor});
      cursor -= 22;
    }
    return items.reverse();
  })();

  return (
    <figure className={styles.wrapper} role="group" aria-labelledby={titleId}>
      <div className={styles.swipeHint} aria-hidden="true">
        {isZh ? '← 左右滑动查看完整图示 →' : '← Swipe horizontally to view full diagram →'}
      </div>
      <div
        className={styles.scrollArea}
        tabIndex={0}
        role="region"
        aria-label={ariaLabel ?? title}>
        <DiagramUidContext.Provider value={uid}>
          <svg
            xmlns="http://www.w3.org/2000/svg"
            width={width}
            height={height}
            viewBox={`0 0 ${width} ${height}`}
            role="img"
            aria-labelledby={titleId}
            aria-label={ariaLabel}
            className={styles.svg}>
            <title id={titleId}>{ariaLabel ?? title}</title>
            <defs>
              {(Object.keys(TONE_COLOR) as Tone[]).map((tone) => (
                <marker
                  key={tone}
                  id={`arr-${tone}-${uid}`}
                  viewBox="0 0 10 10"
                  refX="8.5"
                  refY="5"
                  markerWidth="5.5"
                  markerHeight="5.5"
                  orient="auto-start-reverse">
                  <path d="M0 1.6L8.8 5L0 8.4z" fill={TONE_COLOR[tone].main} />
                </marker>
              ))}
            </defs>

            <rect x="0" y="0" width={width} height={height} fill="var(--diag-bg)" />

            {/* Minimalist Header */}
            <text
              x="28"
              y="34"
              fontFamily={FONT_SANS}
              fontSize="15.5"
              fontWeight="700"
              letterSpacing="-0.2"
              fill="var(--diag-text)">
              {title}
            </text>
            {subtitle && (
              <text
                x="28"
                y="52"
                fontFamily={FONT_SANS}
                fontSize="11"
                fontWeight="400"
                fill="var(--diag-text-subtle)">
                {subtitle}
              </text>
            )}

            {legendLayout.map(({item, x}, i) => (
              <g key={i} transform={`translate(${x}, 35)`}>
                <line
                  x1="0"
                  y1="-4"
                  x2="18"
                  y2="-4"
                  stroke={TONE_COLOR[item.tone].main}
                  strokeWidth="2"
                  strokeDasharray={item.dashed ? '4 3' : undefined}
                  strokeLinecap="round"
                />
                <text
                  x="24"
                  y="0"
                  fontFamily={FONT_SANS}
                  fontSize="10.8"
                  fontWeight="500"
                  fill="var(--diag-text-muted)">
                  {item.label}
                </text>
              </g>
            ))}

            <line
              x1="28"
              y1="66"
              x2={width - 28}
              y2="66"
              stroke="var(--diag-divider)"
              strokeWidth="1"
            />

            {children}
          </svg>
        </DiagramUidContext.Provider>
      </div>
      {caption && <figcaption className={styles.caption}>{caption}</figcaption>}
    </figure>
  );
}

export interface GroupZoneProps {
  x: number;
  y: number;
  w: number;
  h: number;
  label: string;
  tone?: Tone;
  badge?: string;
  dashed?: boolean;
}

export function GroupZone({
  x,
  y,
  w,
  h,
  label,
  tone = 'neutral',
  badge,
  dashed = false,
}: GroupZoneProps): ReactNode {
  const c = TONE_COLOR[tone];
  const badgeW = badge ? Math.max(52, estimateWidth(badge, 9.2) + 16) : 0;

  return (
    <g>
      <rect
        x={x}
        y={y}
        width={w}
        height={h}
        rx="10"
        fill="var(--diag-zone-bg)"
        stroke="var(--diag-zone-border)"
        strokeWidth="1"
        strokeDasharray={dashed ? '5 4' : undefined}
      />
      <text
        x={x + 14}
        y={y + 20}
        fontFamily={FONT_SANS}
        fontSize="11"
        fontWeight="650"
        fill={tone === 'neutral' ? 'var(--diag-text-muted)' : c.text}>
        {label}
      </text>
      {badge && (
        <Pill
          x={x + w - 12 - badgeW}
          y={y + 7}
          w={badgeW}
          h={18}
          label={badge}
          tone={tone}
          fontSize={9}
        />
      )}
    </g>
  );
}

export interface NodeCardProps {
  x: number;
  y: number;
  w: number;
  h: number;
  title: string;
  lines?: string[];
  badge?: string;
  tone?: Tone;
  accent?: 'top' | 'left' | 'none';
  align?: 'center' | 'left';
  subtle?: boolean;
  titleSize?: number;
  lineSize?: number;
  monoLine?: boolean;
}

export function NodeCard({
  x,
  y,
  w,
  h,
  title,
  lines = [],
  badge,
  tone = 'neutral',
  accent = 'top',
  align = 'center',
  subtle = false,
  titleSize = 12,
  lineSize = 10,
  monoLine = false,
}: NodeCardProps): ReactNode {
  const c = TONE_COLOR[tone];
  const lineCount = lines.length;
  const hasBadge = Boolean(badge);
  const badgeH = hasBadge ? 20 : 0;
  const contentH = badgeH + titleSize + 5 + lineCount * (lineSize + 5);
  const startY = y + Math.max(12, (h - contentH) / 2);
  const tx = align === 'center' ? x + w / 2 : x + (accent === 'left' ? 16 : 14);
  const anchor = align === 'center' ? 'middle' : 'start';

  // Restrained editorial borders: emphasize only key states while keeping neutral cards calm.
  const isAccentBorder = tone === 'emerald' || tone === 'rose' || tone === 'amber';

  return (
    <g>
      <rect
        x={x}
        y={y}
        width={w}
        height={h}
        rx="8"
        fill={subtle ? 'var(--diag-card-subtle)' : 'var(--diag-card)'}
        stroke={isAccentBorder ? c.main : 'var(--diag-card-border)'}
        strokeOpacity={isAccentBorder ? 0.55 : 1}
        strokeWidth="1"
      />
      {accent === 'top' && isAccentBorder && (
        <rect x={x + 12} y={y} width={Math.max(16, w - 24)} height="2" rx="1" fill={c.main} />
      )}
      {accent === 'left' && tone !== 'neutral' && (
        <rect
          x={x + 6}
          y={y + 12}
          width="2.5"
          height={Math.max(12, h - 24)}
          rx="1.25"
          fill={c.main}
          opacity={0.85}
        />
      )}
      {badge && (() => {
        const bw = Math.min(w - 20, Math.max(44, estimateWidth(badge, 9) + 14));
        const bx = align === 'center' ? x + (w - bw) / 2 : tx;
        return (
          <Pill
            x={bx}
            y={startY - 2}
            w={bw}
            h={16}
            label={badge}
            tone={tone}
            fontSize={8.8}
          />
        );
      })()}
      <text
        x={tx}
        y={startY + badgeH + titleSize * 0.85}
        fontFamily={FONT_SANS}
        fontSize={titleSize}
        fontWeight="650"
        fill="var(--diag-text)"
        textAnchor={anchor}>
        {title}
      </text>
      {lines.map((line, i) => (
        <text
          key={i}
          x={tx}
          y={startY + badgeH + titleSize + 7 + i * (lineSize + 5) + lineSize * 0.6}
          fontFamily={monoLine ? FONT_MONO : FONT_SANS}
          fontSize={lineSize}
          fontWeight="400"
          fill="var(--diag-text-subtle)"
          textAnchor={anchor}>
          {line}
        </text>
      ))}
    </g>
  );
}

export interface PillProps {
  x: number;
  y: number;
  w?: number;
  h?: number;
  label: string;
  tone?: Tone;
  fontSize?: number;
  mono?: boolean;
  centered?: boolean;
}

export function Pill({
  x,
  y,
  w,
  h = 19,
  label,
  tone = 'neutral',
  fontSize = 9.2,
  mono = false,
  centered = false,
}: PillProps): ReactNode {
  const estW = w ?? Math.max(40, estimateWidth(label, fontSize) + 14);
  const rx = centered ? x - estW / 2 : x;
  const ry = centered ? y - h / 2 : y;
  const isNeutral = tone === 'neutral';
  const c = TONE_COLOR[tone];

  return (
    <g>
      <rect
        x={rx}
        y={ry}
        width={estW}
        height={h}
        rx="5"
        fill={isNeutral ? 'var(--diag-pill-bg)' : c.soft}
        stroke={isNeutral ? 'var(--diag-pill-border)' : c.main}
        strokeOpacity={isNeutral ? 1 : 0.35}
        strokeWidth="1"
      />
      <text
        x={rx + estW / 2}
        y={ry + h / 2 + fontSize * 0.34}
        fontFamily={mono ? FONT_MONO : FONT_SANS}
        fontSize={fontSize}
        fontWeight="600"
        fill={isNeutral ? 'var(--diag-pill-text)' : c.text}
        textAnchor="middle">
        {label}
      </text>
    </g>
  );
}

export interface ArrowProps {
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  tone?: Tone;
  dashed?: boolean;
  both?: boolean;
  label?: string;
  labelOffsetY?: number;
  labelOffsetX?: number;
  labelTone?: Tone;
}

export function Arrow({
  x1,
  y1,
  x2,
  y2,
  tone = 'emerald',
  dashed = false,
  both = false,
  label,
  labelOffsetY = 0,
  labelOffsetX = 0,
  labelTone,
}: ArrowProps): ReactNode {
  const uid = useDiagramUid();
  const mx = (x1 + x2) / 2 + labelOffsetX;
  const my = (y1 + y2) / 2 + labelOffsetY;

  return (
    <g>
      <line
        x1={x1}
        y1={y1}
        x2={x2}
        y2={y2}
        stroke={TONE_COLOR[tone].main}
        strokeWidth="1.5"
        strokeDasharray={dashed ? '4 3.5' : undefined}
        strokeLinecap="round"
        markerEnd={`url(#arr-${tone}-${uid})`}
        markerStart={both ? `url(#arr-${tone}-${uid})` : undefined}
      />
      {label && (
        <g>
          <Pill
            x={mx}
            y={my}
            h={17}
            label={label}
            tone={labelTone ?? 'neutral'}
            fontSize={8.8}
            centered
          />
        </g>
      )}
    </g>
  );
}

export interface CurvedArrowProps {
  d: string;
  tone?: Tone;
  dashed?: boolean;
  both?: boolean;
  label?: string;
  labelX?: number;
  labelY?: number;
  labelTone?: Tone;
}

export function CurvedArrow({
  d,
  tone = 'sky',
  dashed = false,
  both = false,
  label,
  labelX = 0,
  labelY = 0,
  labelTone,
}: CurvedArrowProps): ReactNode {
  const uid = useDiagramUid();
  return (
    <g>
      <path
        d={d}
        fill="none"
        stroke={TONE_COLOR[tone].main}
        strokeWidth="1.5"
        strokeDasharray={dashed ? '4 3.5' : undefined}
        strokeLinecap="round"
        markerEnd={`url(#arr-${tone}-${uid})`}
        markerStart={both ? `url(#arr-${tone}-${uid})` : undefined}
      />
      {label && (
        <Pill
          x={labelX}
          y={labelY}
          h={17}
          label={label}
          tone={labelTone ?? 'neutral'}
          fontSize={8.8}
          centered
        />
      )}
    </g>
  );
}

export interface SeqActor {
  id: string;
  label: string;
  sublabel?: string;
  tone?: Tone;
}

export type SeqStep =
  | {
      kind: 'msg';
      from: string;
      to: string;
      label: string;
      sublabel?: string;
      tone?: Tone;
      dashed?: boolean;
    }
  | {
      kind: 'self';
      actor: string;
      label: string;
      tone?: Tone;
    }
  | {
      kind: 'note';
      actors: string[];
      label: string;
      tone?: Tone;
    }
  | {
      kind: 'divider';
      label: string;
      tone?: Tone;
    };

export interface SequenceDiagramProps {
  title: string;
  subtitle?: string;
  caption?: string;
  actors: SeqActor[];
  steps: SeqStep[];
  width?: number;
  legend?: LegendItem[];
}

export function SequenceDiagram({
  title,
  subtitle,
  caption,
  actors,
  steps,
  width = 1040,
  legend,
}: SequenceDiagramProps): ReactNode {
  const padX = 56;
  const actorW = Math.min(180, Math.floor((width - padX * 2 - (actors.length - 1) * 18) / actors.length));
  const spacing =
    actors.length > 1 ? (width - padX * 2 - actorW) / (actors.length - 1) : 0;

  const actorX = (id: string): number => {
    const idx = actors.findIndex((a) => a.id === id);
    return padX + actorW / 2 + idx * spacing;
  };

  const stepHeights = steps.map((s) => {
    if (s.kind === 'msg') return s.sublabel ? 54 : 42;
    if (s.kind === 'self') return 42;
    if (s.kind === 'note') return 36;
    return 32;
  });

  const topActorsY = 86;
  const actorH = 46;
  const startY = topActorsY + actorH + 22;
  const totalStepsH = stepHeights.reduce((a, b) => a + b, 0);
  const bottomActorsY = startY + totalStepsH + 14;
  const totalH = bottomActorsY + actorH + 22;

  let curY = startY;
  let msgNum = 0;

  return (
    <DiagramFrame width={width} height={totalH} title={title} subtitle={subtitle} legend={legend} caption={caption}>
      {/* Lifelines */}
      {actors.map((a) => {
        const cx = actorX(a.id);
        return (
          <line
            key={`line-${a.id}`}
            x1={cx}
            y1={topActorsY + actorH}
            x2={cx}
            y2={bottomActorsY}
            stroke="var(--diag-line)"
            strokeOpacity="0.4"
            strokeWidth="1"
            strokeDasharray="4 4"
          />
        );
      })}

      {/* Top & bottom actor boxes */}
      {actors.map((a) => {
        const cx = actorX(a.id);
        const bx = cx - actorW / 2;
        return (
          <g key={`actors-${a.id}`}>
            <NodeCard
              x={bx}
              y={topActorsY}
              w={actorW}
              h={actorH}
              title={a.label}
              lines={a.sublabel ? [a.sublabel] : []}
              tone={a.tone ?? 'neutral'}
              accent="none"
              titleSize={11.2}
              lineSize={9.2}
            />
            <NodeCard
              x={bx}
              y={bottomActorsY}
              w={actorW}
              h={actorH}
              title={a.label}
              tone={a.tone ?? 'neutral'}
              accent="none"
              subtle
              titleSize={10.8}
            />
          </g>
        );
      })}

      {/* Steps */}
      {steps.map((s, idx) => {
        const h = stepHeights[idx];
        const y = curY;
        curY += h;

        if (s.kind === 'divider') {
          return (
            <g key={idx}>
              <rect
                x="32"
                y={y + 4}
                width={width - 64}
                height="24"
                rx="5"
                fill="var(--diag-card-subtle)"
                stroke="var(--diag-card-border)"
                strokeWidth="1"
              />
              <text
                x={width / 2}
                y={y + 20}
                fontFamily={FONT_SANS}
                fontSize="10"
                fontWeight="650"
                fill="var(--diag-text-muted)"
                textAnchor="middle">
                {s.label}
              </text>
            </g>
          );
        }

        if (s.kind === 'note') {
          const xs = s.actors.map((id) => actorX(id));
          const minX = Math.min(...xs) - 70;
          const maxX = Math.max(...xs) + 70;
          const clampedX = Math.max(30, minX);
          const clampedW = Math.min(width - 60, maxX - clampedX);
          const tone = s.tone ?? 'amber';
          const c = TONE_COLOR[tone];
          return (
            <g key={idx}>
              <rect
                x={clampedX}
                y={y + 3}
                width={Math.max(120, clampedW)}
                height="26"
                rx="5"
                fill={c.soft}
                stroke={c.main}
                strokeOpacity="0.35"
                strokeWidth="1"
              />
              <text
                x={clampedX + Math.max(120, clampedW) / 2}
                y={y + 20}
                fontFamily={FONT_SANS}
                fontSize="9.6"
                fontWeight="550"
                fill={c.text}
                textAnchor="middle">
                {s.label}
              </text>
            </g>
          );
        }

        if (s.kind === 'self') {
          const cx = actorX(s.actor);
          const tone = s.tone ?? 'neutral';
          const c = TONE_COLOR[tone];
          const labelW = Math.max(88, estimateWidth(s.label, 9.6) + 20);
          return (
            <g key={idx}>
              <path
                d={`M ${cx} ${y + 8} H ${cx + 26} V ${y + 28} H ${cx + 6}`}
                fill="none"
                stroke={c.main}
                strokeWidth="1.5"
              />
              <circle cx={cx + 5} cy={y + 28} r="2.5" fill={c.main} />
              <rect
                x={cx + 34}
                y={y + 6}
                width={Math.min(width - cx - 50, labelW)}
                height="24"
                rx="5"
                fill="var(--diag-card)"
                stroke="var(--diag-card-border)"
                strokeWidth="1"
              />
              <text
                x={cx + 44}
                y={y + 21.5}
                fontFamily={FONT_SANS}
                fontSize="9.4"
                fontWeight="550"
                fill="var(--diag-text-muted)">
                {s.label}
              </text>
            </g>
          );
        }

        msgNum += 1;
        const x1 = actorX(s.from);
        const x2 = actorX(s.to);
        const tone = s.tone ?? 'emerald';
        const lineY = y + (s.sublabel ? 30 : 26);
        const midX = (x1 + x2) / 2;
        const text = `${msgNum}. ${s.label}`;
        const pillW = Math.max(60, estimateWidth(text, 9.2) + 18);

        return (
          <g key={idx}>
            <Arrow
              x1={x1}
              y1={lineY}
              x2={x2 + (x2 > x1 ? -4 : 4)}
              y2={lineY}
              tone={tone}
              dashed={s.dashed}
            />
            <Pill
              x={midX}
              y={lineY - 14}
              w={pillW}
              h={17}
              label={text}
              tone="neutral"
              fontSize={9.2}
              centered
            />
            {s.sublabel && (
              <text
                x={midX}
                y={lineY + 14}
                fontFamily={FONT_SANS}
                fontSize="9"
                fill="var(--diag-text-subtle)"
                textAnchor="middle">
                {s.sublabel}
              </text>
            )}
          </g>
        );
      })}
    </DiagramFrame>
  );
}
