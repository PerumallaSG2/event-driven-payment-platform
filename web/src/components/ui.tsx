import { animate, motion, useReducedMotion } from 'motion/react';
import { type PointerEvent, type ReactNode, useEffect, useId, useRef } from 'react';
import { type Cents } from '../lib/loan';
import { money } from '../lib/format';

/** Every figure on the page goes through this, so digits always line up. */
export const Num = ({ children, className = '' }: { children: ReactNode; className?: string }) => <span className={`num ${className}`}>{children}</span>;

/** Counts from the old value to the new one, and always ends on the exact text. */
export function Counting({ value, format }: { value: number; format: (value: number) => string }) {
  const element = useRef<HTMLSpanElement>(null);
  const shown = useRef(value);
  const still = useReducedMotion();
  const latest = useRef(format);
  latest.current = format;
  useEffect(() => {
    const write = (v: number) => {
      shown.current = v;
      if (element.current) element.current.textContent = latest.current(v);
    };
    if (still) return write(value);
    const run = animate(shown.current, value, { duration: 0.45, ease: [0.16, 1, 0.3, 1], onUpdate: write, onComplete: () => write(value) });
    return () => run.stop();
  }, [value, still]);
  return (
    <span className="num">
      <span ref={element} aria-hidden="true">{format(shown.current)}</span>
      <span className="sr-only">{format(value)}</span>
    </span>
  );
}

export const CountingMoney = ({ value }: { value: Cents }) => <Counting value={Number(value)} format={(v) => money(BigInt(Math.max(0, Math.round(v))))} />;

/** A white surface whose border lights up near the pointer. */
export function Card({ children, className = '', id }: { children: ReactNode; className?: string; id?: string }) {
  const track = (e: PointerEvent<HTMLDivElement>) => {
    const box = e.currentTarget.getBoundingClientRect();
    e.currentTarget.style.setProperty('--x', `${e.clientX - box.left}px`);
    e.currentTarget.style.setProperty('--y', `${e.clientY - box.top}px`);
  };
  return <div className={`card ${className}`} id={id} onPointerMove={track}>{children}</div>;
}

const spring = { type: 'spring', stiffness: 520, damping: 34 } as const;

export function Segmented<T extends string | number>({ label, options, value, onChange, disabled }: {
  label: string; options: readonly { value: T; text: string }[]; value: T; onChange: (value: T) => void; disabled?: boolean;
}) {
  const id = useId();
  return (
    <fieldset className="segmented" disabled={disabled}>
      <legend className="sr-only">{label}</legend>
      {options.map((o) => (
        <label key={o.value}>
          <input type="radio" name={id} checked={o.value === value} onChange={() => onChange(o.value)} />
          {o.value === value && <motion.span className="segment" layoutId={id} transition={spring} />}
          <span className="segment-text">{o.text}</span>
        </label>
      ))}
    </fieldset>
  );
}

export function Switch({ checked, onChange, labelledBy }: { checked: boolean; onChange: (checked: boolean) => void; labelledBy: string }) {
  return (
    <button type="button" role="switch" aria-checked={checked} aria-labelledby={labelledBy} className="switch" onClick={() => onChange(!checked)}>
      <motion.span className="knob" layout transition={spring} />
    </button>
  );
}
