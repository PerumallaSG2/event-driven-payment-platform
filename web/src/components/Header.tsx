import { Moon, Sun } from 'lucide-react';
import { useState } from 'react';
import { brand } from '../brand';

export function Header() {
  const [theme, setTheme] = useState(document.documentElement.dataset.theme ?? 'light');
  const other = theme === 'dark' ? 'light' : 'dark';
  const toggle = () => {
    document.documentElement.dataset.theme = other;
    setTheme(other);
    try { localStorage.setItem('theme', other); } catch { /* the choice just isn't remembered */ }
  };
  return (
    <header className="header">
      <div className="wrap header-row">
        <a className="wordmark" href="#main">
          <svg viewBox="0 0 32 32" aria-hidden="true"><path d="M5 7c8 0 12 17 22 17" /><circle cx="27" cy="24" r="3.5" /></svg>
          {brand.name}
        </a>
        <span className="demo-note">Demo, not a lender</span>
        <nav aria-label="Page">
          <a href="#pay">Pay</a>
          <a href="#schedule">Schedule</a>
          <a href="#behind">How it works</a>
        </nav>
        <button className="icon-button" onClick={toggle} aria-label={`Switch to ${other} mode`}>
          {theme === 'dark' ? <Sun size={18} /> : <Moon size={18} />}
        </button>
      </div>
    </header>
  );
}
