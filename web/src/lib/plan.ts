/** What the page adds on top of the loan rules: paying extra, paying every two weeks, and payments made early. */
import { type Cents, type Day, type Installment, type Terms, interestFor, min, plusMonths, schedule } from './loan';

export interface Plan {
  /** Added to every monthly payment. */
  extra: Cents;
  /** Every payment is rounded up to a multiple of this. 0 is off. */
  roundUpTo: Cents;
  /** One more installment every December. */
  decemberPayment: boolean;
}

export type PaymentKind = 'standard' | 'principal';

/** A payment made in the drawer, on the day the loan starts, so no interest is due yet and all of it is principal. */
export interface MadePayment {
  id: string;
  kind: PaymentKind;
  amount: Cents;
  account: string;
  day: Day;
  balanceAfter: Cents;
}

export interface Row extends Omit<Installment, 'unpaidInterest'> {
  /** The part above the installment. */
  extra: Cents;
}

export interface Outcome {
  rows: Row[];
  interest: Cents;
  payoff: Day;
}

const MAX_ROWS = 1000;
const isDecember = (day: Day) => new Date(day * 86_400_000).getUTCMonth() === 11;

function run(balance: Cents, rate: bigint, from: Day, dueOn: (index: number) => Day, amountOn: (due: Day) => Cents, installment: Cents): Outcome {
  const rows: Row[] = [];
  let interest = 0n;
  let carried = 0n;
  let last = from;
  for (let i = 0; balance > 0n && i < MAX_ROWS; i++) {
    const due = dueOn(i);
    const interestDue = carried + interestFor(balance, rate, due - last);
    const amount = min(amountOn(due), interestDue + balance);
    const toInterest = min(amount, interestDue);
    carried = interestDue - toInterest;
    balance -= amount - toInterest;
    interest += toInterest;
    rows.push({
      number: i + 1, due, days: due - last, amount, interest: toInterest, principal: amount - toInterest, balance,
      extra: amount > installment ? amount - installment : 0n,
    });
    last = due;
  }
  return { rows, interest, payoff: rows.at(-1)?.due ?? from };
}

/** The loan as agreed: only the installments, nothing paid early. */
export function standard(terms: Terms): Outcome {
  const rows: Row[] = schedule(terms).map(({ unpaidInterest: _, ...row }) => ({ ...row, extra: 0n }));
  return { rows, interest: rows.reduce((sum, r) => sum + r.interest, 0n), payoff: rows.at(-1)!.due };
}

export function planned(terms: Terms, installment: Cents, plan: Plan, made: readonly MadePayment[] = []): Outcome {
  const paid = made.reduce((sum, p) => sum + p.amount, 0n);
  // A standard payment also covers the next installments. A principal-only payment doesn't.
  const covered = Number(made.filter((p) => p.kind === 'standard').reduce((sum, p) => sum + p.amount, 0n) / installment);
  const amountOn = (due: Day) => {
    const amount = installment + plan.extra + (plan.decemberPayment && isDecember(due) ? installment : 0n);
    return plan.roundUpTo > 0n ? ((amount + plan.roundUpTo - 1n) / plan.roundUpTo) * plan.roundUpTo : amount;
  };
  return run(terms.principal - paid, terms.rate, terms.start, (i) => plusMonths(terms.firstDue, i + covered), amountOn, installment);
}

/** Half an installment every 14 days. That is 26 halves a year, one full installment more than 12 months. */
export function biweekly(terms: Terms, installment: Cents): Outcome {
  const half = (installment + 1n) / 2n;
  return run(terms.principal, terms.rate, terms.start, (i) => terms.start + 14 * (i + 1), () => half, half);
}

/** Whole months between two payoff dates. */
export function monthsBetween(from: Day, to: Day): number {
  const a = new Date(from * 86_400_000);
  const b = new Date(to * 86_400_000);
  const months = (b.getUTCFullYear() - a.getUTCFullYear()) * 12 + b.getUTCMonth() - a.getUTCMonth();
  return Math.max(0, b.getUTCDate() < a.getUTCDate() && plusMonths(from, months) > to ? months - 1 : months);
}
