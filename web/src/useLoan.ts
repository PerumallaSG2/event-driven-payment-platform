import { useMemo, useState } from 'react';
import { type Cents, type Terms, plusMonths, toDay } from './lib/loan';
import { type MadePayment, type Outcome, type PaymentKind, type Plan, planned, standard } from './lib/plan';

const today = (() => {
  const now = new Date();
  return toDay(now.getFullYear(), now.getMonth() + 1, now.getDate());
})();

export interface Loan {
  terms: Terms;
  installment: Cents;
  plan: Plan;
  agreed: Outcome;
  outcome: Outcome;
  made: readonly MadePayment[];
  balance: Cents;
  setTerms: (change: Partial<Pick<Terms, 'principal' | 'rate' | 'months'>>) => void;
  setPlan: (change: Partial<Plan>) => void;
  pay: (amount: Cents, kind: PaymentKind, account: string) => MadePayment;
  undoPayments: () => void;
}

/** One loan for the whole page: every section shows the same numbers. */
export function useLoan(): Loan {
  const [terms, changeTerms] = useState<Terms>({ principal: 2_400_000n, rate: 74_900n, months: 60, start: today, firstDue: plusMonths(today, 1) });
  const [plan, changePlan] = useState<Plan>({ extra: 12_000n, roundUpTo: 0n, decemberPayment: false });
  const [made, setMade] = useState<readonly MadePayment[]>([]);

  const agreed = useMemo(() => standard(terms), [terms]);
  const installment = agreed.rows[0]!.amount;
  const outcome = useMemo(() => planned(terms, installment, plan, made), [terms, installment, plan, made]);
  const balance = made.at(-1)?.balanceAfter ?? terms.principal;

  return {
    terms, installment, plan, agreed, outcome, made, balance,
    // Another loan has other payments, so the ones made so far go.
    setTerms: (change) => { changeTerms((t) => ({ ...t, ...change })); setMade([]); },
    setPlan: (change) => changePlan((p) => ({ ...p, ...change })),
    pay: (amount, kind, account) => {
      const payment = { id: crypto.randomUUID(), kind, amount, account, day: today, balanceAfter: balance - amount };
      setMade((m) => [...m, payment]);
      return payment;
    },
    undoPayments: () => setMade([]),
  };
}
