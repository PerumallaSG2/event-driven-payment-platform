/**
 * The loan rules of services/loan-service (loan/domain), in TypeScript. loan.test.ts compares them with results of the
 * Java code. Amounts are whole cents in a bigint, dates are days since 1970, and a rate is percent x 10,000 (7.5 % is
 * 75000n), so nothing is ever rounded by accident.
 */

export type Cents = bigint;
export type Day = number;

export interface Terms {
  principal: Cents;
  rate: bigint;
  months: number;
  start: Day;
  firstDue: Day;
}

export interface Installment {
  number: number;
  due: Day;
  days: number;
  amount: Cents;
  interest: Cents;
  principal: Cents;
  unpaidInterest: Cents;
  balance: Cents;
}

const DAY_MS = 86_400_000;

export const toDay = (year: number, month: number, date: number): Day => Date.UTC(year, month - 1, date) / DAY_MS;

export const min = (a: bigint, b: bigint): bigint => (a < b ? a : b);

/** Keeps the day of the month where it can: Jan 31 plus one month is Feb 28, plus two is Mar 31. */
export function plusMonths(day: Day, months: number): Day {
  const d = new Date(day * DAY_MS);
  const total = d.getUTCFullYear() * 12 + d.getUTCMonth() + months;
  const year = Math.floor(total / 12);
  const month = (total % 12) + 1;
  const last = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return toDay(year, month, Math.min(d.getUTCDate(), last));
}

/** Rounds half to even. For amounts that are never negative. */
export function divide(a: bigint, b: bigint): bigint {
  const q = a / b;
  const twice = (a % b) * 2n;
  return twice > b || (twice === b && q % 2n === 1n) ? q + 1n : q;
}

/** Simple daily interest, actual/365, rounded once to the cent. */
export const interestFor = (principal: Cents, rate: bigint, days: number): Cents =>
  divide(principal * rate * BigInt(Math.max(0, days)), 365n * 100n * 10_000n);

function payingOff(terms: Terms, amount: Cents): Installment[] | null {
  const rows: Installment[] = [];
  let balance = terms.principal;
  let unpaidInterest = 0n;
  let from = terms.start;
  for (let number = 1; number <= terms.months; number++) {
    const due = plusMonths(terms.firstDue, number - 1);
    const interestDue = unpaidInterest + interestFor(balance, terms.rate, due - from);
    const paid = min(amount, interestDue + balance);
    const interest = min(paid, interestDue);
    unpaidInterest = interestDue - interest;
    balance -= paid - interest;
    rows.push({ number, due, days: due - from, amount: paid, interest, principal: paid - interest, unpaidInterest, balance });
    if (balance === 0n) return rows;
    from = due;
  }
  return null;
}

/** Equal installments: the smallest whole-cent amount that pays the loan off within the term. */
export function schedule(terms: Terms): Installment[] {
  let enough = terms.principal + interestFor(terms.principal, terms.rate, terms.firstDue - terms.start);
  let tooLittle = 0n;
  while (enough - tooLittle > 1n) {
    const middle = (enough + tooLittle) / 2n;
    if (payingOff(terms, middle)) enough = middle;
    else tooLittle = middle;
  }
  const rows = payingOff(terms, enough);
  if (!rows) throw new Error('unreachable: the whole loan with its first interest always pays it off');
  return rows;
}
