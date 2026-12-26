import type { Loan } from '../useLoan';
import { money } from '../lib/format';
import { interestFor } from '../lib/loan';
import { BiweeklyCard } from './BiweeklyCard';
import { PayCard } from './PayCard';
import { RulesCard } from './RulesCard';
import { Card, CountingMoney, Num } from './ui';

export function Capabilities({ loan }: { loan: Loan }) {
  const daily = interestFor(loan.balance, loan.terms.rate, 1);
  const perThousand = interestFor(100_000n, loan.terms.rate, 1);
  return (
    <section className="section" id="pay">
      <div className="wrap">
        <h2>Small changes, one loan</h2>
        <p className="section-lead">Everything below uses the loan you set above. Change one part and the rest follows.</p>
        <div className="bento">
          <PayCard loan={loan} />
          <BiweeklyCard loan={loan} />
          <RulesCard loan={loan} />
          <Card className="daily">
            <h3>What it costs per day</h3>
            <p className="daily-figure"><CountingMoney value={daily} /></p>
            <p className="hint">Every <Num>$1,000</Num> you pay off takes <Num>{money(perThousand)}</Num> off that, starting the same day.</p>
          </Card>
        </div>
      </div>
    </section>
  );
}
