import { useMemo, useRef } from 'react';
import type { Loan } from '../useLoan';
import { dollars, money } from '../lib/format';
import { type Plan, planned } from '../lib/plan';
import { Card, Num, Switch } from './ui';

const NOTHING: Plan = { extra: 0n, roundUpTo: 0n, decemberPayment: false };

export function RulesCard({ loan }: { loan: Loan }) {
  const { terms, installment, plan, setPlan } = loan;
  const lastExtra = useRef(plan.extra);
  if (plan.extra > 0n) lastExtra.current = plan.extra;
  const extra = lastExtra.current;

  const rules = [
    { id: 'round', name: <>Round up to the next <Num>$50</Num></>, on: plan.roundUpTo > 0n, only: { ...NOTHING, roundUpTo: 5_000n }, set: (on: boolean) => setPlan({ roundUpTo: on ? 5_000n : 0n }) },
    { id: 'december', name: <>One more payment each December</>, on: plan.decemberPayment, only: { ...NOTHING, decemberPayment: true }, set: (on: boolean) => setPlan({ decemberPayment: on }) },
    { id: 'extra', name: <>Add <Num>{dollars(extra)}</Num> every month</>, on: plan.extra > 0n, only: { ...NOTHING, extra }, set: (on: boolean) => setPlan({ extra: on ? extra : 0n }) },
  ];
  const base = useMemo(() => planned(terms, installment, NOTHING).interest, [terms, installment]);
  const saving = (only: Plan) => {
    const interest = planned(terms, installment, only).interest;
    return base > interest ? base - interest : 0n;
  };

  return (
    <Card className="rules">
      <h3>Rules that pay a bit more</h3>
      <ul>
        {rules.map((r) => (
          <li key={r.id}>
            <div>
              <span id={`rule-${r.id}`}>{r.name}</span>
              <span className="hint">saves <Num>{money(saving(r.only))}</Num> on its own</span>
            </div>
            <Switch checked={r.on} onChange={r.set} labelledBy={`rule-${r.id}`} />
          </li>
        ))}
      </ul>
    </Card>
  );
}
