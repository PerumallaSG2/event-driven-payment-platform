import { ChevronDown, Download } from 'lucide-react';
import { AnimatePresence, motion } from 'motion/react';
import { useEffect, useState } from 'react';
import { brand } from '../brand';
import type { Loan } from '../useLoan';
import { date, isoDate, money, percent } from '../lib/format';
import { type Cents, type Day, interestFor } from '../lib/loan';
import type { MadePayment, Row } from '../lib/plan';
import { Num, Segmented } from './ui';

const FILTERS = [{ value: 'upcoming', text: 'Upcoming' }, { value: 'paid', text: 'Paid' }, { value: 'all', text: 'All' }] as const;
type Filter = (typeof FILTERS)[number]['value'];
const PAGE = 8;

interface Entry {
  key: string;
  day: Day;
  badge: { text: string; tone: 'good' | 'next' | 'plain' };
  amount: Cents;
  principal: Cents;
  interest: Cents;
  balance: Cents;
  row?: Row;
  paid?: MadePayment;
}

function save(name: string, type: string, text: string) {
  const url = URL.createObjectURL(new Blob([text], { type }));
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

const plain = (cents: Cents) => money(cents).replace(/[$,]/g, '');

export function Ledger({ loan }: { loan: Loan }) {
  const { outcome, made, terms, installment } = loan;
  const [filter, setFilter] = useState<Filter>('upcoming');
  const [open, setOpen] = useState<string | null>(null);
  const [count, setCount] = useState(PAGE);
  useEffect(() => setCount(PAGE), [filter, terms]);

  const paid = made.map((p): Entry => ({
    key: p.id, day: p.day, badge: { text: p.kind === 'principal' ? 'Principal applied' : 'Cleared', tone: 'good' },
    amount: p.amount, principal: p.amount, interest: 0n, balance: p.balanceAfter, paid: p,
  }));
  const upcoming = outcome.rows.map((r, i): Entry => ({
    key: `due-${r.number}`, day: r.due, badge: i === 0 ? { text: 'Next', tone: 'next' } : { text: 'Scheduled', tone: 'plain' },
    amount: r.amount, principal: r.principal, interest: r.interest, balance: r.balance, row: r,
  }));
  const entries = filter === 'paid' ? paid : filter === 'upcoming' ? upcoming : [...paid, ...upcoming];
  const tallest = entries.reduce((most, e) => (e.amount > most ? e.amount : most), installment);

  const csv = () => save(`${brand.name.toLowerCase()}-schedule.csv`, 'text/csv', ['date,status,amount,principal,interest,balance_after',
    ...[...paid, ...upcoming].map((e) => [isoDate(e.day), e.badge.text, plain(e.amount), plain(e.principal), plain(e.interest), plain(e.balance)].join(','))].join('\n') + '\n');

  return (
    <section className="section" id="schedule">
      <div className="wrap">
        <div className="ledger-head">
          <div>
            <h2>Every payment, and where it goes</h2>
            <p className="section-lead"><Num>{outcome.rows.length}</Num> payments left, with <Num>{money(outcome.interest)}</Num> in interest still to come.</p>
          </div>
          <div className="ledger-tools">
            <Segmented label="Show" options={FILTERS} value={filter} onChange={setFilter} />
            <button className="button small" onClick={csv}><Download size={16} aria-hidden="true" />Download CSV</button>
          </div>
        </div>

        <div className="ledger card-flat">
          <div className="ledger-columns" aria-hidden="true"><span>Date</span><span>Status</span><span>Principal and interest</span><span>Amount</span><span>Left after</span><span /></div>
          {entries.length === 0 && <p className="empty">{filter === 'paid' ? <>No payments yet. <a href="#pay">Make one</a> and its receipt shows up here.</> : 'Nothing left to pay.'}</p>}
          <ul>
            {entries.slice(0, count).map((e) => {
              const expanded = open === e.key;
              return (
                <li key={e.key} className={expanded ? 'open' : ''}>
                  <button className="entry" aria-expanded={expanded} onClick={() => setOpen(expanded ? null : e.key)}>
                    <Num className="entry-date">{date(e.day)}</Num>
                    <span className={`badge ${e.badge.tone}`}>{e.badge.text}</span>
                    <span className="split" style={{ width: `${Math.max(6, (Number(e.amount) / Number(tallest)) * 100)}%` }}>
                      <span className="sr-only">{money(e.principal)} principal, {money(e.interest)} interest</span>
                      <i className="principal" style={{ flexGrow: Number(e.principal) }} /><i className="interest" style={{ flexGrow: Number(e.interest) }} />
                    </span>
                    <Num className="entry-amount">{money(e.amount)}</Num>
                    <Num className="entry-left">{money(e.balance)}</Num>
                    <ChevronDown size={18} aria-hidden="true" className="chevron" />
                  </button>
                  <AnimatePresence initial={false}>
                    {expanded && (
                      <motion.div className="detail" initial={{ height: 0, opacity: 0 }} animate={{ height: 'auto', opacity: 1 }} exit={{ height: 0, opacity: 0 }} transition={{ duration: 0.22, ease: [0.16, 1, 0.3, 1] }}>
                        <Detail entry={e} rate={terms.rate} />
                      </motion.div>
                    )}
                  </AnimatePresence>
                </li>
              );
            })}
          </ul>
          {entries.length > count && <button className="more" onClick={() => setCount((c) => c + 12)}>Show 12 more of <Num>{entries.length - count}</Num></button>}
        </div>
        <p className="legend-line"><i className="principal" />Principal <i className="interest" />Interest</p>
      </div>
    </section>
  );
}

function Detail({ entry: e, rate }: { entry: Entry; rate: bigint }) {
  if (e.paid) {
    const p = e.paid;
    const receipt = [`${brand.name} demo receipt`, 'No money was moved.', '', `Receipt   ${p.id}`, `Date      ${date(p.day)}`, `From      ${p.account}`,
      `Kind      ${p.kind === 'principal' ? 'Principal only' : 'Standard'}`, `Amount    ${money(p.amount)}`, `Principal ${money(p.amount)}`, 'Interest  $0.00', `Left      ${money(p.balanceAfter)}`, ''].join('\n');
    return (
      <div className="detail-inner">
        <dl>
          <div><dt>From</dt><dd><Num>{p.account}</Num></dd></div>
          <div><dt>Kind</dt><dd>{p.kind === 'principal' ? 'Principal only' : 'Standard'}</dd></div>
          <div><dt>Interest</dt><dd><Num>$0.00</Num>, because the loan started today</dd></div>
          <div><dt>Receipt</dt><dd><Num>{p.id.slice(0, 8)}</Num></dd></div>
        </dl>
        <button className="button small" onClick={() => save(`receipt-${p.id.slice(0, 8)}.txt`, 'text/plain', receipt)}><Download size={16} aria-hidden="true" />Download receipt</button>
      </div>
    );
  }
  const r = e.row!;
  const before = r.balance + r.principal;
  // On long, expensive loans a payment can be less than a long month's interest. The rest moves to the next one.
  const exact = interestFor(before, rate, r.days) === r.interest;
  return (
    <div className="detail-inner">
      <dl>
        <div><dt>Interest</dt><dd>{exact ? <><Num>{money(before)}</Num> at <Num>{percent(rate)}</Num> for <Num>{r.days}</Num> days is <Num>{money(r.interest)}</Num></> : <><Num>{money(r.interest)}</Num>, part of it carried between months</>}</dd></div>
        <div><dt>Principal</dt><dd><Num>{money(r.principal)}</Num> comes off the balance</dd></div>
        {r.extra > 0n && <div><dt>Extra</dt><dd><Num>{money(r.extra)}</Num> above the agreed payment</dd></div>}
      </dl>
    </div>
  );
}
