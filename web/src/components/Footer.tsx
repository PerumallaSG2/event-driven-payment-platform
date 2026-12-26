import { brand } from '../brand';

export function Footer() {
  return (
    <footer className="footer">
      <div className="wrap">
        <p>{brand.name} is an invented company in a demo by {brand.author}. It isn't a lender, no bank is involved, and nothing you type leaves this page.</p>
        <p><a href={brand.repository}>Source code</a></p>
      </div>
    </footer>
  );
}
