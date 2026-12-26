# Loan payoff demo

A page where anyone can try a loan: change the terms, pay extra, make a payment and read the whole schedule.
**[Open it](https://perumallasg2.github.io/event-driven-payment-platform/)**

It runs in the browser and isn't connected to the Java services. "Remainder" is an invented company.

- `src/lib/loan.ts` has the loan rules of [loan-service](../docs/loan-service.md): interest for each real day, whole
  cents in a `bigint`, no floating point. The tests compare it with 60 schedules written by the Java code.
- `src/lib/plan.ts` adds what only this page has: paying extra, rounding up, every two weeks, principal only.
- `public/inside.html` shows what the services do with a payment, and what happens when one of them crashes. It's one
  file without a build step, and also a simulation.

React, TypeScript and Vite, with Motion for movement and Lucide for icons. The chart is plain SVG.

```bash
npm install
npm run dev      # http://localhost:5173
npm test
npm run build
```

A push to `main` publishes the page through `.github/workflows/web.yml`.
