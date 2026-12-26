import { Check, Landmark } from 'lucide-react';
import { AnimatePresence, motion } from 'motion/react';
import { useEffect, useRef, useState } from 'react';
import type { Loan } from '../useLoan';
import { date, money, parseMoney } from '../lib/format';
import { type Day, interestFor, min } from '../lib/loan';
import { type MadePayment, type PaymentKind, planned } from '../lib/plan';
import { Card, CountingMoney, Num, Segmented } from './ui';

const ACCOUNTS = ['Chase •••• 4821', 'Savings •••• 0936'];
const KINDS = [{ value: 'principal', text: 'Principal only' }, { value: 'standard', text: 'Standard' }] as const;

export function PayCard({ loan }: { loan: Loan }) {
  const { balance, installment, terms, plan, made, outcome } = loan;
  const [account, setAccount] = useState(ACCOUNTS[0]!);
  const [kind, setKind] = useState<PaymentKind>('principal');
  const suggested = min(installment, balance);
  const [text, setText] = useState(money(suggested));
  const [step, setStep] = useState<'form' | 'sending' | 'done'>('form');
  const [receipt, setReceipt] = useState<{ payment: MadePayment; saved: bigint; next: Day | undefined } | null>(null);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const again = useRef<HTMLButtonElement>(null);

  useEffect(() => { setText(money(suggested)); }, [suggested]);
  useEffect(() => { clearTimeout(timer.current); setStep('form'); }, [terms]);
  useEffect(() => () => clearTimeout(timer.current), []);
  useEffect(() => { if (step === 'done') again.current?.focus({ preventScroll: true }); }, [step]);

  const amount = parseMoney(text);
  const problem = amount === null || amount === 0n ? 'Enter an amount, such as 250.00.' : amount > balance ? `Only ${money(balance)} is left on this loan.` : null;
  const ready = problem ? 0n : amount!;

  const send = () => {
    if (problem || step !== 'form') return;
    setStep('sending');
    timer.current = setTimeout(() => {
      const payment = loan.pay(ready, kind, account);
      const after = planned(terms, installment, plan, [...made, payment]);
      setReceipt({ payment, saved: outcome.interest > after.interest ? outcome.interest - after.interest : 0n, next: after.rows[0]?.due });
      setStep('done');
    }, 900);
  };

  return (
    <Card className="pay">
      <h3>Make a payment</h3>
      <p className="hint">Nothing is charged. It changes the numbers on this page.</p>
      {balance === 0n && step !== 'done' ? (
        <div className="paid-off">
          <p>This loan is paid off.</p>
          <button className="button" onClick={loan.undoPayments}>Start again</button>
        </div>
      ) : (
        <AnimatePresence mode="wait" initial={false}>
          {step !== 'done' ? (
            <motion.form key="form" initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0, y: -8 }} transition={{ duration: 0.18 }} onSubmit={(e) => { e.preventDefault(); send(); }}>
              <fieldset className="accounts" disabled={step === 'sending'}>
                <legend>From</legend>
                {ACCOUNTS.map((a) => (
                  <label key={a}>
                    <input type="radio" name="account" checked={a === account} onChange={() => setAccount(a)} />
                    <span><Landmark size={16} aria-hidden="true" />{a.split(' ')[0]} <Num>{a.split(' ').slice(1).join(' ')}</Num></span>
                  </label>
                ))}
              </fieldset>
              <Segmented label="Kind of payment" options={KINDS} value={kind} onChange={setKind} disabled={step === 'sending'} />
              <p className="hint kind">
                {kind === 'standard' ? <>Also counts as your payment for <Num>{date(outcome.rows[0]?.due ?? terms.firstDue)}</Num>.</> : <>Goes on top. Your next payment on <Num>{date(outcome.rows[0]?.due ?? terms.firstDue)}</Num> stays.</>}
              </p>
              <label className="amount">
                <span>Amount</span>
                <input className="num" type="text" inputMode="decimal" value={text} disabled={step === 'sending'} aria-invalid={!!problem} aria-describedby="pay-problem" onChange={(e) => setText(e.target.value)} />
              </label>
              <p className="problem" id="pay-problem" role="alert">{problem}</p>
              <dl className="after">
                <div><dt>Left after this</dt><dd><CountingMoney value={balance - ready} /></dd></div>
                <div><dt>Interest per day after this</dt><dd><CountingMoney value={interestFor(balance - ready, terms.rate, 1)} /></dd></div>
              </dl>
              <button className="button primary" disabled={!!problem || step === 'sending'}>
                {step === 'sending' ? 'Sending…' : <>Pay <Num>{money(ready)}</Num></>}
              </button>
            </motion.form>
          ) : receipt && (
            <motion.div key="done" className="confirmed" role="status" initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }} exit={{ opacity: 0 }} transition={{ type: 'spring', stiffness: 380, damping: 28 }}>
              <motion.span className="tick" initial={{ scale: 0 }} animate={{ scale: 1 }} transition={{ type: 'spring', stiffness: 500, damping: 18, delay: 0.08 }}><Check size={26} strokeWidth={3} aria-hidden="true" /></motion.span>
              <p className="confirmed-amount"><Num>{money(receipt.payment.amount)}</Num> paid</p>
              <dl className="after">
                <div><dt>From</dt><dd><Num>{receipt.payment.account}</Num></dd></div>
                <div><dt>Went to principal</dt><dd><Num>{money(receipt.payment.amount)}</Num></dd></div>
                <div><dt>Left on the loan</dt><dd><Num>{money(receipt.payment.balanceAfter)}</Num></dd></div>
                {receipt.saved > 0n && <div><dt>Future interest avoided</dt><dd className="good"><Num>{money(receipt.saved)}</Num></dd></div>}
                {receipt.next !== undefined && <div><dt>Next payment</dt><dd><Num>{date(receipt.next)}</Num></dd></div>}
              </dl>
              <div className="confirmed-actions">
                <button ref={again} className="button" onClick={() => setStep('form')}>{receipt.payment.balanceAfter > 0n ? 'Make another' : 'Done'}</button>
                <a className="button" href="#schedule">See it in the schedule</a>
              </div>
            </motion.div>
          )}
        </AnimatePresence>
      )}
    </Card>
  );
}
