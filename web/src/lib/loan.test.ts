import { describe, expect, it } from 'vitest';
import java from './java-schedules.json';
import { plusMonths, schedule, toDay } from './loan';

describe('the loan rules', () => {
  // Written by the Java class Schedule. Each row: due, days, amount, interest, principal, unpaid interest, balance.
  it('give the same schedules as loan-service, to the cent', () => {
    for (const loan of java) {
      const rows = schedule({ ...loan, principal: BigInt(loan.principal), rate: BigInt(loan.rate) });
      expect(rows.map((r) => [r.due, r.days, r.amount, r.interest, r.principal, r.unpaidInterest, r.balance].join(' '))).toEqual(loan.rows);
    }
  });

  it('keep the day of the month where it exists', () => {
    const jan31 = toDay(2027, 1, 31);
    expect(plusMonths(jan31, 1)).toBe(toDay(2027, 2, 28));
    expect(plusMonths(jan31, 2)).toBe(toDay(2027, 3, 31));
    expect(plusMonths(toDay(2026, 12, 31), 2)).toBe(toDay(2027, 2, 28));
  });
});
