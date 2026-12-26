import { type CSSProperties, useEffect, useState } from 'react';

interface Props {
  label: string;
  hint?: string;
  /** The values the slider stops at, lowest first. */
  stops: readonly bigint[];
  value: bigint;
  onChange: (value: bigint) => void;
  format: (value: bigint) => string;
  parse: (text: string) => bigint | null;
  ends: readonly [string, string];
  accent?: boolean;
}

/** A slider and a text box for the same number. The box takes any value in range, also between two stops. */
export function RangeField({ label, hint, stops, value, onChange, format, parse, ends, accent }: Props) {
  const [text, setText] = useState(format(value));
  const [wrong, setWrong] = useState(false);
  const low = stops[0]!;
  const high = stops.at(-1)!;
  useEffect(() => { setText(format(value)); setWrong(false); }, [value, format]);

  const commit = () => {
    const typed = parse(text);
    if (typed === null) return setWrong(true);
    const next = typed < low ? low : typed > high ? high : typed;
    setText(format(next));
    setWrong(false);
    onChange(next);
  };
  const above = stops.findIndex((s) => s >= value);
  const position = above < 0 ? stops.length - 1 : above > 0 && stops[above]! - value > value - stops[above - 1]! ? above - 1 : above;
  const id = label.toLowerCase().replace(/\W+/g, '-');

  return (
    <div className={`range ${accent ? 'accent' : ''}`}>
      <div className="range-top">
        <label htmlFor={id}>{label}</label>
        <input
          className="num" type="text" inputMode="decimal" aria-label={`${label}, exact value`} aria-invalid={wrong} value={text}
          onChange={(e) => setText(e.target.value)} onBlur={commit} onFocus={(e) => e.target.select()}
          onKeyDown={(e) => { if (e.key === 'Enter') commit(); }}
        />
      </div>
      <input
        id={id} type="range" min={0} max={stops.length - 1} value={position} aria-valuetext={format(value)}
        style={{ '--fill': `${(position / (stops.length - 1)) * 100}%` } as CSSProperties}
        onChange={(e) => onChange(stops[Number(e.target.value)]!)}
      />
      <div className="range-ends num" aria-hidden="true"><span>{ends[0]}</span><span>{ends[1]}</span></div>
      {wrong ? <p className="problem" role="alert">Enter a number from {format(low)} to {format(high)}.</p> : hint && <p className="hint">{hint}</p>}
    </div>
  );
}
