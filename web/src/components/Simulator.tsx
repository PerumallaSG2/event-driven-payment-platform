import { useMemo } from 'react';
import type { Loan } from '../useLoan';
import { date, dollars, duration, money, parseMoney, percent } from '../lib/format';
import { monthsBetween } from '../lib/plan';
import { PayoffChart } from './PayoffChart';
import { RangeField } from './RangeField';
import { Counting, CountingMoney, Num, Segmented } from './ui';

const steps = (from: number, to: number, by: number) => Array.from({ length: Math.floor((to - from) / by) + 1 }, (_, i) => BigInt(from + i * by));
// Small steps for small loans, larger ones for mortgages. In cents.
const BALANCES = [...steps(100_000, 1_950_000, 50_000), ...steps(2_000_000, 9_900_000, 100_000), ...steps(10_000_000, 50_000_000, 500_000)];
const RATES = steps(0, 300_000, 500);
const YEARS = [1, 3, 5, 10, 15, 30].map((y) => ({ value: y * 12, text: `${y} yr` }));

const parseRate = (text: string) => {
  const match = text.trim().replace(/%$/, '').match(/^(\d{1,3})(?:\.(\d{1,4}))?$/);
  return match ? BigInt(match[1]!) * 10_000n + BigInt((match[2] ?? '').padEnd(4, '0')) : null;
};

export function Simulator({ loan }: { loan: Loan }) {
  const { terms, plan, installment, agreed, outcome } = loan;
  // Up to one more installment a month.
  const extras = useMemo(() => {
    const top = Math.max(10_000, Math.ceil(Number(installment) / 5_000) * 5_000);
    return steps(0, top, top > 100_000 ? 2_500 : 500);
  }, [installment]);
  const setTerms = (change: Parameters<typeof loan.setTerms>[0]) => loan.setTerms(change);
  const saved = agreed.interest > outcome.interest ? agreed.interest - outcome.interest : 0n;
  const sooner = monthsBetween(outcome.payoff, agreed.payoff);

  return (
    <section className="hero">
      <div className="wrap">
        <h1>
          {plan.extra > 0n ? <>See what an extra <Num>{dollars(plan.extra)}</Num> a month does to your loan.</> : <>See what paying a little extra does to your loan.</>}
        </h1>
        <p className="lead">Move the sliders. Interest is counted for each real day and rounded to the cent, the way a loan servicer bills it.</p>

        <div className="simulator card-flat">
          <form className="controls" onSubmit={(e) => e.preventDefault()}>
            <RangeField label="Loan balance" stops={BALANCES} value={terms.principal} onChange={(principal) => setTerms({ principal })} format={money} parse={parseMoney} ends={['$1,000', '$500,000']} />
            <RangeField label="Yearly rate" stops={RATES} value={terms.rate} onChange={(rate) => setTerms({ rate })} format={percent} parse={parseRate} ends={['0%', '30%']} />
            <div className="field">
              <span className="field-label" aria-hidden="true">Time to pay it back</span>
              <Segmented label="Time to pay it back" options={YEARS} value={terms.months} onChange={(months) => setTerms({ months })} />
              <p className="hint">Your payment: <Num>{money(installment)}</Num> a month from <Num>{date(terms.firstDue)}</Num></p>
            </div>
            <RangeField accent label="Extra monthly principal" stops={extras} value={plan.extra} onChange={(extra) => loan.setPlan({ extra })} format={money} parse={parseMoney} ends={['$0', dollars(extras.at(-1)!)]} />
          </form>

          <div className="results">
            <dl className="outcome">
              <div>
                <dt>Interest saved</dt>
                <dd className={saved > 0n ? 'good' : ''}><CountingMoney value={saved} /></dd>
                <dd className="hint">out of <Num>{money(agreed.interest)}</Num></dd>
              </div>
              <div>
                <dt>Paid off sooner by</dt>
                <dd className={sooner > 0 ? 'good' : ''}><Counting value={sooner} format={(v) => duration(Math.round(v))} /></dd>
                <dd className="hint">done on <Num>{date(outcome.payoff)}</Num></dd>
              </div>
            </dl>
            <PayoffChart start={terms.start} principal={terms.principal} startBalance={loan.balance} agreed={agreed} outcome={outcome} />
          </div>
        </div>
      </div>
    </section>
  );
}
