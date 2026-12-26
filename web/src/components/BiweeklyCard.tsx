import { motion } from 'motion/react';
import { useMemo, useState } from 'react';
import type { Loan } from '../useLoan';
import { date, money } from '../lib/format';
import { plusMonths } from '../lib/loan';
import { biweekly } from '../lib/plan';
import { Card, CountingMoney, Num, Segmented } from './ui';

const OPTIONS = [{ value: 'monthly', text: 'Monthly' }, { value: 'biweekly', text: 'Every two weeks' }] as const;

export function BiweeklyCard({ loan }: { loan: Loan }) {
  const { terms, installment, agreed } = loan;
  const [cadence, setCadence] = useState<(typeof OPTIONS)[number]['value']>('biweekly');
  const often = useMemo(() => biweekly(terms, installment), [terms, installment]);
  const shown = cadence === 'biweekly' ? often : agreed;
  const saved = agreed.interest > often.interest ? agreed.interest - often.interest : 0n;

  const yearEnd = plusMonths(terms.start, 12);
  const marks = shown.rows.filter((r) => r.due <= yearEnd);
  const tallest = Number(agreed.rows[0]!.amount);

  return (
    <Card className="biweekly">
      <div className="card-head">
        <h3>Half the payment, twice as often</h3>
        <Segmented label="How often to pay" options={OPTIONS} value={cadence} onChange={setCadence} />
      </div>
      <div className="year" role="img" aria-label={`${marks.length} payments of ${money(shown.rows[0]!.amount)} in the next 12 months`}>
        {marks.map((r) => (
          <motion.i
            key={`${cadence}-${r.number}`} style={{ left: `${((r.due - terms.start) / (yearEnd - terms.start)) * 100}%`, height: `${Math.max(8, (Number(r.amount) / tallest) * 100)}%` }}
            initial={{ scaleY: 0 }} animate={{ scaleY: 1 }} transition={{ type: 'spring', stiffness: 420, damping: 30, delay: r.number * 0.012 }}
          />
        ))}
      </div>
      <p className="year-text"><Num>{marks.length}</Num> payments of <Num>{money(shown.rows[0]!.amount)}</Num> in the next 12 months</p>
      <dl className="trio">
        <div><dt>Total interest</dt><dd><CountingMoney value={shown.interest} /></dd></div>
        <div><dt>Last payment</dt><dd><Num>{date(shown.payoff)}</Num></dd></div>
        <div><dt>Saved every two weeks</dt><dd className={saved > 0n ? 'good' : ''}><Num>{money(saved)}</Num></dd></div>
      </dl>
      <p className="hint">A year has 26 two-week periods, so you make 13 full payments instead of 12. That extra one is where most of the saving comes from.</p>
    </Card>
  );
}
