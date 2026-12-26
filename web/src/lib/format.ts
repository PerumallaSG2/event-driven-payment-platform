import type { Cents, Day } from './loan';

const at = (day: Day) => new Date(day * 86_400_000);
const format = (options: Intl.DateTimeFormatOptions) => new Intl.DateTimeFormat('en-US', { timeZone: 'UTC', ...options });
const full = format({ month: 'short', day: 'numeric', year: 'numeric' });
const short = format({ month: 'short', year: 'numeric' });

const commas = (digits: string) => digits.replace(/\B(?=(\d{3})+$)/g, ',');

export const money = (cents: Cents): string => `$${commas((cents / 100n).toString())}.${(cents % 100n).toString().padStart(2, '0')}`;
/** Without cents, rounded down, for chart axes and slider ends. */
export const dollars = (cents: Cents): string => `$${commas((cents / 100n).toString())}`;
export const percent = (rate: bigint): string => `${(Number(rate) / 10_000).toFixed(2)}%`;
export const date = (day: Day): string => full.format(at(day));
export const month = (day: Day): string => short.format(at(day));
export const isoDate = (day: Day): string => at(day).toISOString().slice(0, 10);

export function duration(months: number): string {
  const years = Math.floor(months / 12);
  const rest = months % 12;
  const parts = [];
  if (years) parts.push(`${years} yr`);
  if (rest || !years) parts.push(`${rest} mo`);
  return parts.join(' ');
}

/** "1,200.50" to cents. Null unless it is an amount with at most two decimals. */
export function parseMoney(text: string): Cents | null {
  const match = text.trim().replace(/^\$/, '').replace(/,/g, '').match(/^(\d{1,10})(?:\.(\d{1,2}))?$/);
  return match ? BigInt(match[1]!) * 100n + BigInt((match[2] ?? '').padEnd(2, '0')) : null;
}
