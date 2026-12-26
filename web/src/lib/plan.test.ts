import { describe, expect, it } from 'vitest';
import { parseMoney, money, duration } from './format';
import { type Terms, plusMonths, schedule, toDay } from './loan';
import { type MadePayment, type Outcome, type Plan, biweekly, monthsBetween, planned, standard } from './plan';

const start = toDay(2026, 12, 26);
const terms: Terms = { principal: 2_400_000n, rate: 74_900n, months: 60, start, firstDue: plusMonths(start, 1) };
const installment = schedule(terms)[0]!.amount;
const nothing: Plan = { extra: 0n, roundUpTo: 0n, decemberPayment: false };
const made = (kind: MadePayment['kind'], amount: bigint): MadePayment => ({ id: '1', kind, amount, account: '', day: start, balanceAfter: 0n });
const principal = (o: Outcome) => o.rows.reduce((sum, r) => sum + r.principal, 0n);

describe('a payoff plan', () => {
  it('without anything extra is the agreed schedule', () => {
    const plan = planned(terms, installment, nothing);
    expect(plan.rows).toEqual(standard(terms).rows);
    expect(plan.interest).toBe(standard(terms).interest);
  });

  it('always pays back exactly the loan', () => {
    const plans = [{ ...nothing, extra: 12_000n }, { ...nothing, roundUpTo: 5_000n }, { ...nothing, decemberPayment: true }, { extra: 777n, roundUpTo: 5_000n, decemberPayment: true }];
    for (const p of plans) expect(principal(planned(terms, installment, p))).toBe(terms.principal);
    expect(principal(biweekly(terms, installment))).toBe(terms.principal);
  });

  it('costs less interest and ends earlier the more is paid', () => {
    let before = planned(terms, installment, nothing);
    for (const extra of [5_000n, 10_000n, 50_000n]) {
      const now = planned(terms, installment, { ...nothing, extra });
      expect(now.interest).toBeLessThan(before.interest);
      expect(now.payoff).toBeLessThan(before.payoff);
      before = now;
    }
  });

  it('rounds payments up and adds one in December', () => {
    const rounded = planned(terms, installment, { ...nothing, roundUpTo: 5_000n });
    expect(rounded.rows.slice(0, -1).every((r) => r.amount % 5_000n === 0n && r.amount - installment < 5_000n)).toBe(true);
    const december = planned(terms, installment, { ...nothing, decemberPayment: true }).rows.slice(0, -1);
    for (const r of december) expect(r.amount).toBe(new Date(r.due * 86_400_000).getUTCMonth() === 11 ? installment * 2n : installment);
  });

  it('skips the installments a standard payment covers, but none for principal only', () => {
    const early = planned(terms, installment, nothing, [made('standard', installment)]);
    const principalOnly = planned(terms, installment, nothing, [made('principal', installment)]);
    expect(early.rows[0]!.due).toBe(plusMonths(terms.firstDue, 1));
    expect(principalOnly.rows[0]!.due).toBe(terms.firstDue);
    expect(principalOnly.interest).toBeLessThan(early.interest);
    expect(principal(early)).toBe(terms.principal - installment);
  });

  it('has nothing left once the balance is paid', () => {
    expect(planned(terms, installment, nothing, [made('principal', terms.principal)]).rows).toEqual([]);
  });

  it('works without interest', () => {
    const free = { ...terms, rate: 0n };
    expect(planned(free, schedule(free)[0]!.amount, { ...nothing, extra: 100n }).interest).toBe(0n);
  });
});

describe('every two weeks', () => {
  it('pays 14 days apart and saves interest', () => {
    const o = biweekly(terms, installment);
    expect(new Set(o.rows.map((r) => r.days))).toEqual(new Set([14]));
    expect(o.interest).toBeLessThan(standard(terms).interest);
  });
});

describe('formatting', () => {
  it('counts whole months', () => {
    expect(monthsBetween(toDay(2027, 1, 31), toDay(2027, 2, 28))).toBe(1);
    expect(monthsBetween(toDay(2027, 1, 26), toDay(2027, 3, 25))).toBe(1);
    expect(monthsBetween(toDay(2027, 3, 1), toDay(2027, 1, 1))).toBe(0);
    expect(duration(14)).toBe('1 yr 2 mo');
    expect(duration(0)).toBe('0 mo');
  });

  it('reads and writes amounts', () => {
    expect(money(123_456_789n)).toBe('$1,234,567.89');
    expect(parseMoney('$1,200.5')).toBe(120_050n);
    for (const bad of ['', 'abc', '1.234', '-5', '1e5']) expect(parseMoney(bad)).toBeNull();
  });
});
