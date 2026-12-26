import { Behind } from './components/Behind';
import { Capabilities } from './components/Capabilities';
import { Footer } from './components/Footer';
import { Header } from './components/Header';
import { Ledger } from './components/Ledger';
import { Simulator } from './components/Simulator';
import { useLoan } from './useLoan';

export function App() {
  const loan = useLoan();
  return (
    <>
      <a className="skip" href="#main">Skip to the simulator</a>
      <Header />
      <main id="main">
        <Simulator loan={loan} />
        <Capabilities loan={loan} />
        <Ledger loan={loan} />
        <Behind />
      </main>
      <Footer />
    </>
  );
}
