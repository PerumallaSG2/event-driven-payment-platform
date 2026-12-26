import { animate, useReducedMotion } from 'motion/react';
import { type KeyboardEvent, type PointerEvent, useEffect, useMemo, useRef, useState } from 'react';
import type { Cents, Day } from '../lib/loan';
import { dollars, money, month } from '../lib/format';
import type { Outcome, Row } from '../lib/plan';
import { Num } from './ui';

const HEIGHT = 340;
const PAD = { top: 12, right: 12, bottom: 28, left: 12 };
const SAMPLES = 120;

function useWidth() {
  const ref = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(640);
  useEffect(() => {
    const observer = new ResizeObserver(([entry]) => entry && setWidth(entry.contentRect.width));
    if (ref.current) observer.observe(ref.current);
    return () => observer.disconnect();
  }, []);
  return [ref, width] as const;
}

/** Glides from the old curve to the new one, so a slider never makes the chart jump. */
function useGliding(target: readonly number[]) {
  const still = useReducedMotion();
  const [shown, setShown] = useState(target);
  const current = useRef(target);
  useEffect(() => {
    if (still) { current.current = target; setShown(target); return; }
    const from = current.current;
    const run = animate(0, 1, {
      duration: 0.35, ease: [0.16, 1, 0.3, 1],
      onUpdate: (t) => { current.current = target.map((v, i) => from[i]! + (v - from[i]!) * t); setShown(current.current); },
    });
    return () => run.stop();
  }, [target, still]);
  return shown;
}

/** The balance at evenly spaced moments, as a share of the loan. Straight lines between payments. */
function sample(rows: readonly Row[], start: Day, end: Day, from: Cents, principal: Cents): number[] {
  const points = [{ day: start, balance: Number(from) }, ...rows.map((r) => ({ day: r.due, balance: Number(r.balance) }))];
  let i = 0;
  return Array.from({ length: SAMPLES + 1 }, (_, s) => {
    const day = start + ((end - start) * s) / SAMPLES;
    while (i < points.length - 2 && points[i + 1]!.day < day) i++;
    const a = points[i]!;
    const b = points[i + 1] ?? a;
    const t = b.day === a.day ? 1 : Math.min(1, Math.max(0, (day - a.day) / (b.day - a.day)));
    return (a.balance + (b.balance - a.balance) * t) / Number(principal);
  });
}

function niceStep(top: number) {
  const rough = top / 4;
  const power = 10 ** Math.floor(Math.log10(rough));
  return [1, 2, 2.5, 5, 10].map((m) => m * power).find((s) => s >= rough)!;
}

export function PayoffChart({ start, principal, startBalance, agreed, outcome }: {
  start: Day; principal: Cents; startBalance: Cents; agreed: Outcome; outcome: Outcome;
}) {
  const [ref, width] = useWidth();
  const [picked, setPicked] = useState<number | null>(null);
  const end = agreed.payoff;
  const inner = { width: Math.max(1, width - PAD.left - PAD.right), height: HEIGHT - PAD.top - PAD.bottom };
  const x = (day: Day) => PAD.left + ((day - start) / (end - start)) * inner.width;
  const y = (share: number) => PAD.top + (1 - share) * inner.height;

  const standardLine = useGliding(useMemo(() => sample(agreed.rows, start, end, principal, principal), [agreed, start, end, principal]));
  // The plan's line stops where the loan ends, so its last day glides along with its balances.
  const [planEnd = end, ...planLine] = useGliding(
    useMemo(() => [outcome.payoff, ...sample(outcome.rows, start, outcome.payoff, startBalance, principal)], [outcome, start, startBalance, principal]),
  );
  const path = (line: readonly number[], last: Day) => line.map((v, i) => `${i ? 'L' : 'M'}${x(start + ((last - start) * i) / SAMPLES).toFixed(1)},${y(v).toFixed(1)}`).join('');

  const top = Number(principal);
  const step = niceStep(top);
  const lines = Array.from({ length: Math.floor(top / step) }, (_, i) => (i + 1) * step);
  const months = agreed.rows.length;
  const every = Math.max(1, Math.ceil(months / Math.max(2, Math.floor(inner.width / 110))));
  const ticks = agreed.rows.filter((r) => r.number % every === 0 && x(r.due) < width - 40);

  const row = picked === null ? null : agreed.rows[Math.min(picked, months - 1)]!;
  // The plan can have its own dates (after an early payment), so take its last payment up to that day.
  const planRow = row && outcome.rows.findLast((r) => r.due <= row.due);
  const done = row ? row.due >= outcome.payoff : false;

  const point = (e: PointerEvent<HTMLDivElement>) => {
    const left = e.clientX - e.currentTarget.getBoundingClientRect().left;
    const day = start + ((left - PAD.left) / inner.width) * (end - start);
    const next = agreed.rows.findIndex((r) => r.due >= day);
    const i = next < 0 ? months - 1 : next > 0 && agreed.rows[next]!.due - day > day - agreed.rows[next - 1]!.due ? next - 1 : next;
    setPicked(i);
  };
  const key = (e: KeyboardEvent) => {
    const jump = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1, PageUp: 12, PageDown: -12, Home: -months, End: months }[e.key];
    if (jump === undefined) return;
    e.preventDefault();
    setPicked((p) => Math.min(months - 1, Math.max(0, (p ?? -1) + jump)));
  };
  const describe = row
    ? `${month(row.due)}: ${money(row.balance)} left as agreed, ${done ? 'paid off with your plan' : `${money(planRow?.balance ?? startBalance)} left with your plan`}`
    : 'Use the arrow keys to read the chart month by month';

  return (
    <div className="chart">
      <div
        ref={ref} className="chart-area" tabIndex={0} role="slider" aria-label="Balance over time" aria-valuemin={1} aria-valuemax={months}
        aria-valuenow={(picked ?? 0) + 1} aria-valuetext={describe} onPointerMove={point} onPointerDown={point}
        onPointerLeave={() => setPicked(null)} onBlur={() => setPicked(null)} onKeyDown={key}
      >
        <svg width={width} height={HEIGHT} aria-hidden="true">
          {lines.map((v) => (
            <g key={v}>
              <line className="grid-line" x1={PAD.left} x2={width - PAD.right} y1={y(v / top)} y2={y(v / top)} />
              <text className="axis" x={width - PAD.right} y={y(v / top) - 5} textAnchor="end">{dollars(BigInt(Math.round(v)))}</text>
            </g>
          ))}
          <line className="base-line" x1={PAD.left} x2={width - PAD.right} y1={y(0)} y2={y(0)} />
          {ticks.map((r) => <text key={r.number} className="axis" x={x(r.due)} y={HEIGHT - 8} textAnchor="middle">{month(r.due)}</text>)}
          <path className="plan-area" d={`${path(planLine, planEnd)}L${x(planEnd)},${y(0)}L${PAD.left},${y(0)}Z`} />
          <path className="standard-line" d={path(standardLine, end)} />
          <path className="plan-line" d={path(planLine, planEnd)} />
          <circle className="plan-end" cx={x(planEnd)} cy={y(0)} r={5} />
          {row && (
            <g>
              <line className="cursor" x1={x(row.due)} x2={x(row.due)} y1={PAD.top} y2={y(0)} />
              <circle className="standard-dot" cx={x(row.due)} cy={y(Number(row.balance) / top)} r={4.5} />
              {!done && <circle className="plan-dot" cx={x(row.due)} cy={y(Number(planRow?.balance ?? startBalance) / top)} r={4.5} />}
            </g>
          )}
        </svg>
        {row && (
          <div className="tooltip" style={x(row.due) > width / 2 ? { right: width - x(row.due) + 14 } : { left: x(row.due) + 14 }}>
            <strong className="num">{month(row.due)}</strong>
            <Reading name="As agreed" row={row} balance={row.balance} />
            {done && planRow?.due !== row.due ? <p className="good">Your plan: paid off</p> : <Reading name="Your plan" row={planRow} balance={planRow?.balance ?? startBalance} plan />}
          </div>
        )}
      </div>
      <ul className="legend">
        <li><i className="key-plan" />Your plan, done <Num>{month(outcome.payoff)}</Num></li>
        <li><i className="key-standard" />As agreed, done <Num>{month(agreed.payoff)}</Num></li>
      </ul>
    </div>
  );
}

function Reading({ name, row, balance, plan }: { name: string; row?: Row | null; balance: Cents; plan?: boolean }) {
  return (
    <dl className={plan ? 'reading plan' : 'reading'}>
      <div><dt>{name}</dt><dd className="num">{money(balance)}</dd></div>
      {row && <div className="sub"><dt>Principal</dt><dd className="num">{money(row.principal)}</dd></div>}
      {row && <div className="sub"><dt>Interest</dt><dd className="num">{money(row.interest)}</dd></div>}
    </dl>
  );
}
