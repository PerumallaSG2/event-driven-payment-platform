import { brand } from '../brand';

const WORKS = ['The schedule, with interest for each real day', 'Paying extra, which lowers the principal', 'Late fees and payoff quotes', 'Each payment happens once, also after a crash or a lost reply'];
const DESIGNED = ['Every-two-weeks plans and payment rules', 'Principal-only payments', 'Linked bank accounts and receipts'];

export function Behind() {
  return (
    <section className="section" id="behind">
      <div className="wrap behind">
        <div className="behind-main">
          <h2>What happens after you press Pay</h2>
          <p>A real payment passes through five programs that only talk by sending messages. Any of them can stop halfway. The hard part is making sure the money still moves exactly once.</p>
          <p>There is a second page where you can crash one of them during a payment and watch what the others do.</p>
          <a className="button invert" href="./inside.html">Crash a service and watch</a>
        </div>
        <div className="behind-lists">
          <h3>Works in the Java services today</h3>
          <ul>{WORKS.map((t) => <li key={t}>{t}</li>)}</ul>
          <h3>Only designed on this page so far</h3>
          <ul className="muted">{DESIGNED.map((t) => <li key={t}>{t}</li>)}</ul>
          <p className="hint">This page runs in your browser and isn't connected to the services. Its schedules are tested against the output of the Java code, to the cent. <a href={brand.repository}>Read the source</a></p>
        </div>
      </div>
    </section>
  );
}
