import React, {createContext, useContext, useId, type ReactNode} from 'react';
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

  return (
    <figure className={styles.wrapper} role="group" aria-labelledby={titleId}>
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
            <pattern id={`dot-${uid}`} width="24" height="24" patternUnits="userSpaceOnUse">
              <circle cx="1.5" cy="1.5" r="1.05" fill="var(--diag-dot)" />
            </pattern>
            <radialGradient id={`glow-e-${uid}`} cx="28%" cy="46%" r="38%">
              <stop offset="0%" stopColor="var(--diag-glow-emerald)" stopOpacity="1" />
              <stop offset="100%" stopColor="var(--diag-glow-emerald)" stopOpacity="0" />
            </radialGradient>
            <radialGradient id={`glow-c-${uid}`} cx="74%" cy="52%" r="38%">
              <stop offset="0%" stopColor="var(--diag-glow-sky)" stopOpacity="1" />
              <stop offset="100%" stopColor="var(--diag-glow-sky)" stopOpacity="0" />
            </radialGradient>
            <filter id={`sh-${uid}`} x="-8%" y="-8%" width="116%" height="124%">
              <feDropShadow
                dx="0"
                dy="5"
                stdDeviation="8"
                floodColor="#0f172a"
                floodOpacity="0.08"
              />
            </filter>
            {(Object.keys(TONE_COLOR) as Tone[]).map((tone) => (
              <marker
                key={tone}
                id={`arr-${tone}-${uid}`}
                viewBox="0 0 10 10"
                refX="8.5"
                refY="5"
                markerWidth="6.5"
                markerHeight="6.5"
                orient="auto-start-reverse">
                <path d="M0 1.4L9 5L0 8.6z" fill={TONE_COLOR[tone].main} />
              </marker>
            ))}
          </defs>

          <rect x="0" y="0" width={width} height={height} rx="15" fill="var(--diag-bg)" />
          <rect x="0" y="0" width={width} height={height} rx="15" fill={`url(#dot-${uid})`} />
          <rect x="0" y="0" width={width} height={height} rx="15" fill={`url(#glow-e-${uid})`} />
          <rect x="0" y="0" width={width} height={height} rx="15" fill={`url(#glow-c-${uid})`} />

          {/* Header */}
          <text
            x="28"
            y="34"
            fontFamily={FONT_SANS}
            fontSize="16.5"
            fontWeight="700"
            fill="var(--diag-text)">
            {title}
          </text>
          {subtitle && (
            <text
              x="28"
              y="53"
              fontFamily={FONT_SANS}
              fontSize="11.2"
              fontWeight="450"
              fill="var(--diag-text-subtle)">
              {subtitle}
            </text>
          )}

          {legend && legend.length > 0 && (
            <g transform={`translate(${width - 28}, 36)`}>
              {(() => {
                let offset = 0;
                return [...legend].reverse().map((item, i) => {
                  const approxW = Math.max(54, item.label.length * 9.2 + 28);
                  offset += approxW;
                  const x = -offset;
                  return (
                    <g key={i} transform={`translate(${x}, 0)`}>
                      <line
                        x1="0"
                        y1="-4"
                        x2="20"
                        y2="-4"
                        stroke={TONE_COLOR[item.tone].main}
                        strokeWidth="2.5"
                        strokeDasharray={item.dashed ? '4 3' : undefined}
                        strokeLinecap="round"
                      />
                      <text
                        x="26"
                        y="0"
                        fontFamily={FONT_SANS}
                        fontSize="10.5"
                        fontWeight="500"
                        fill="var(--diag-text-muted)">
                        {item.label}
                      </text>
                    </g>
                  );
                });
              })()}
            </g>
          )}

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
  return (
    <g>
      <rect
        x={x}
        y={y}
        width={w}
        height={h}
        rx="14"
        fill="var(--diag-zone-bg)"
        stroke={tone === 'neutral' ? 'var(--diag-zone-border)' : c.main}
        strokeOpacity={tone === 'neutral' ? 1 : 0.45}
        strokeWidth="1.25"
        strokeDasharray={dashed ? '6 4' : undefined}
      />
      <text
        x={x + 14}
        y={y + 21}
        fontFamily={FONT_SANS}
        fontSize="11.2"
        fontWeight="700"
        fill={tone === 'neutral' ? 'var(--diag-text-muted)' : c.text}>
        {label}
      </text>
      {badge && (
        <Pill
          x={x + w - 12 - Math.max(52, badge.length * 7.8 + 18)}
          y={y + 8}
          w={Math.max(52, badge.length * 7.8 + 18)}
          h={18}
          label={badge}
          tone={tone}
          fontSize={9.2}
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
  titleSize = 12.2,
  lineSize = 10.2,
  monoLine = false,
}: NodeCardProps): ReactNode {
  const uid = useDiagramUid();
  const c = TONE_COLOR[tone];
  const lineCount = lines.length;
  const hasBadge = Boolean(badge);
  const badgeH = hasBadge ? 20 : 0;
  const contentH = badgeH + titleSize + 6 + lineCount * (lineSize + 5);
  const startY = y + Math.max(14, (h - contentH) / 2);
  const tx = align === 'center' ? x + w / 2 : x + (accent === 'left' ? 18 : 14);
  const anchor = align === 'center' ? 'middle' : 'start';

  return (
    <g filter={subtle ? undefined : `url(#sh-${uid})`}>
      <rect
        x={x}
        y={y}
        width={w}
        height={h}
        rx="11"
        fill={subtle ? 'var(--diag-card-subtle)' : 'var(--diag-card)'}
        stroke={tone === 'neutral' ? 'var(--diag-card-border)' : c.main}
        strokeOpacity={tone === 'neutral' ? 1 : subtle ? 0.45 : 0.68}
        strokeWidth={subtle ? 1 : 1.35}
      />
      {accent === 'top' && tone !== 'neutral' && (
        <rect x={x + 14} y={y} width={Math.max(16, w - 28)} height="3.2" rx="1.6" fill={c.main} />
      )}
      {accent === 'left' && tone !== 'neutral' && (
        <rect
          x={x + 8}
          y={y + 12}
          width="3.5"
          height={Math.max(12, h - 24)}
          rx="1.8"
          fill={c.main}
        />
      )}
      {badge && (
        <g>
          {(() => {
            const bw = Math.min(w - 20, Math.max(46, badge.length * 7.6 + 18));
            const bx = align === 'center' ? x + (w - bw) / 2 : tx;
            return (
              <Pill
                x={bx}
                y={startY - 2}
                w={bw}
                h={17}
                label={badge}
                tone={tone}
                fontSize={9}
              />
            );
          })()}
        </g>
      )}
      <text
        x={tx}
        y={startY + badgeH + titleSize * 0.85}
        fontFamily={FONT_SANS}
        fontSize={titleSize}
        fontWeight="700"
        fill="var(--diag-text)"
        textAnchor={anchor}>
        {title}
      </text>
      {lines.map((line, i) => (
        <text
          key={i}
          x={tx}
          y={startY + badgeH + titleSize + 8 + i * (lineSize + 5) + lineSize * 0.6}
          fontFamily={monoLine ? FONT_MONO : FONT_SANS}
          fontSize={lineSize}
          fontWeight="450"
          fill="var(--diag-text-muted)"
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
  h = 20,
  label,
  tone = 'neutral',
  fontSize = 9.5,
  mono = false,
  centered = false,
}: PillProps): ReactNode {
  const estW = w ?? Math.max(42, estimateWidth(label, fontSize) + 16);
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
        rx={h / 2}
        fill={isNeutral ? 'var(--diag-pill-bg)' : c.soft}
        stroke={isNeutral ? 'var(--diag-pill-border)' : c.main}
        strokeOpacity={isNeutral ? 1 : 0.65}
        strokeWidth="1"
      />
      <text
        x={rx + estW / 2}
        y={ry + h / 2 + fontSize * 0.34}
        fontFamily={mono ? FONT_MONO : FONT_SANS}
        fontSize={fontSize}
        fontWeight="650"
        fill={isNeutral ? 'var(--diag-pill-text)' : c.text}
        textAnchor="middle">
        {label}
      </text>
    </g>
  );
}

function estimateWidth(text: string, fontSize: number): number {
  let width = 0;
  for (const ch of text) {
    width += ch.charCodeAt(0) > 127 ? fontSize * 1.02 : fontSize * 0.58;
  }
  return Math.ceil(width);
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
        strokeWidth="2"
        strokeDasharray={dashed ? '5 4' : undefined}
        strokeLinecap="round"
        markerEnd={`url(#arr-${tone}-${uid})`}
        markerStart={both ? `url(#arr-${tone}-${uid})` : undefined}
      />
      {label && (
        <Pill
          x={mx}
          y={my}
          h={18}
          label={label}
          tone={labelTone ?? tone}
          fontSize={9}
          centered
        />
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
        strokeWidth="2"
        strokeDasharray={dashed ? '5 4' : undefined}
        strokeLinecap="round"
        markerEnd={`url(#arr-${tone}-${uid})`}
        markerStart={both ? `url(#arr-${tone}-${uid})` : undefined}
      />
      {label && (
        <Pill
          x={labelX}
          y={labelY}
          h={18}
          label={label}
          tone={labelTone ?? tone}
          fontSize={9}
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
  const actorH = 48;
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
            strokeOpacity="0.45"
            strokeWidth="1.5"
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
              accent="top"
              titleSize={11.5}
              lineSize={9.4}
            />
            <NodeCard
              x={bx}
              y={bottomActorsY}
              w={actorW}
              h={actorH}
              title={a.label}
              tone={a.tone ?? 'neutral'}
              accent="top"
              subtle
              titleSize={11}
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
          const tone = s.tone ?? 'sky';
          const c = TONE_COLOR[tone];
          return (
            <g key={idx}>
              <rect
                x="32"
                y={y + 4}
                width={width - 64}
                height="24"
                rx="6"
                fill={c.soft}
                stroke={c.main}
                strokeOpacity="0.4"
                strokeWidth="1"
              />
              <text
                x={width / 2}
                y={y + 20}
                fontFamily={FONT_SANS}
                fontSize="10.2"
                fontWeight="700"
                fill={c.text}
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
                rx="7"
                fill={c.soft}
                stroke={c.main}
                strokeOpacity="0.6"
                strokeWidth="1"
              />
              <text
                x={clampedX + Math.max(120, clampedW) / 2}
                y={y + 20}
                fontFamily={FONT_SANS}
                fontSize="9.8"
                fontWeight="600"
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
                d={`M ${cx} ${y + 8} H ${cx + 28} V ${y + 28} H ${cx + 6}`}
                fill="none"
                stroke={c.main}
                strokeWidth="1.8"
              />
              <circle cx={cx + 5} cy={y + 28} r="2.8" fill={c.main} />
              <rect
                x={cx + 34}
                y={y + 6}
                width={Math.min(width - cx - 50, labelW)}
                height="24"
                rx="6"
                fill="var(--diag-card)"
                stroke={c.main}
                strokeOpacity="0.55"
                strokeWidth="1"
              />
              <text
                x={cx + 44}
                y={y + 22}
                fontFamily={FONT_SANS}
                fontSize="9.6"
                fontWeight="600"
                fill="var(--diag-text)">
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
        const pillW = Math.max(60, estimateWidth(text, 9.6) + 18);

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
              h={18}
              label={text}
              tone={tone}
              fontSize={9.4}
              centered
            />
            {s.sublabel && (
              <text
                x={midX}
                y={lineY + 14}
                fontFamily={FONT_SANS}
                fontSize="9.2"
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
