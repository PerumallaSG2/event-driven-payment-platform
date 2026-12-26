# loan-service

Fixed-rate loans with monthly instalments, repaid through payment-api. The service keeps the terms, the balance and the
history of payments. It never touches the ledger: money moves only as an ordinary payment from the borrower's account
to the servicing (lender's) account. Creating a loan records money that was already lent; it doesn't pay it out.

All money rules are in [`domain/`](../services/loan-service/src/main/java/com/gopi/payments/loan/domain), plain Java
without Spring.

## API

| Request | Answer |
|---|---|
| `POST /loans` | 201. Interest starts today; the first due date must be after today and within two months. |
| `GET /loans/{id}` | Terms, today's balance, the next instalment due (`nextDue`), the total overdue and since when (`pastDue`), and the payment in flight, if any |
| `GET /loans/{id}/schedule` | The instalments agreed at the start |
| `POST /loans/{id}/payments` | 201 PENDING. Needs an `Idempotency-Key`; `payoffQuoteId` only when paying a quote |
| `GET /loans/{id}/payments` | Every payment with its status and allocation, oldest first |
| `POST /loans/{id}/payoff-quotes` | 201. The amount that closes the loan, good through a date up to 30 days ahead |

Errors are ProblemDetails:

| Status | When |
|---|---|
| 400 | An invalid field, a first due date out of range, or a missing or blank `Idempotency-Key` |
| 404 | No such loan, or no such quote for this loan |
| 409 | A payment is in flight, the loan is closed, the quote expired or is outdated, or the same key is being processed (`Retry-After: 1`) |
| 422 | More than the payoff, not the quoted amount, or the key was used for a different request |

A repeated request with the same key gets the first answer again, with `Idempotent-Replayed: true`. payment-api forgets
a key after 24 h. Here the key is a column of the payment and is kept as long as the payment.

## Interest

**Simple daily interest, actual/365 on the outstanding principal:**

```
interest = principal x annual rate x days since the last payment / 365
```

- The days are real calendar days. The divisor is always 365, so a leap year costs one day more.
- Only principal earns interest. Unpaid interest and fees don't.
- Interest is rounded once per payment, to cents, HALF_EVEN. A payment on the day of the previous one adds none.
- Days are counted in one time zone, `loans.time-zone` (default `America/New_York`), not the server's.
- Nothing accrues by a nightly job. The balance is stored as of the last payment, and what is owed on any later day is
  worked out from there.

**The schedule** uses the same day count. The textbook formula charges 1/12 of the yearly rate every month, which is
not what a loan with daily interest accrues: January has 31 days and February 28. For the example below it gives an
instalment of 2,052.83, and here it is 2,052.27. With two different rules, a borrower who paid every instalment on time
would still end up with a small difference. With one rule they end at exactly 0.00.

- The instalment is the smallest amount in whole cents that pays the loan off within its term. All instalments are
  equal except the last, which is whatever is left and never more than the others. The principal parts add up to the
  loan exactly.
- Early in a long loan the instalment is little more than a month's interest, and a longer period can cost more than
  that. 250,000.00 at 6.5 % over 360 months, with 38 days to the first due date, has an instalment of 1,582.70 and
  1,691.78 of interest in the first period. The first instalment then pays interest only, and the missing 109.08
  (`unpaidInterest` in the schedule) moves to the second one, without interest on it.
- Rounding up to a cent matters on tiny loans, and on very long ones at high rates. The last instalment can then be
  much smaller than the others, or the loan ends some months early and the schedule has fewer rows than the term:
  5.00 over 480 months at 0 % is 250 instalments of 0.02.
- Due dates are counted from the first one: Jan 31, Feb 28, Mar 31.
- The split into interest and principal holds for payments made on the due date. Paying earlier costs less interest and
  paying later costs more. So after early payments the last instalment is more than what is owed (and is refused as an
  overpayment), and after late ones a small balance is left. Use a payoff quote for the last payment.

## Where a payment goes

1. Late fees
2. Interest accrued up to the day of the payment
3. Principal

Anything above the instalment therefore reduces principal, and with it the interest from that day on. It also counts
towards the next instalments. More than the payoff is refused, not refunded.

**Late fee:** 5 % of the overdue part of an instalment (`loans.late-fee-percent`), on the first day after 10 days of
grace (`loans.grace-days`), at most once per instalment. An instalment is overdue when everything paid so far is less
than everything due so far. Payments count in full there, also the part that paid a fee. Otherwise one late fee would
make the next instalment look short, and cause a fee on the fee.

Both settings are copied into the loan when it is created, so changing them only affects new loans.

## Worked example

12,000.00 at 9 % over 6 months, created on 2026-12-31, first due on 2027-01-31.

| # | Due | Days | Instalment | Interest | Principal | Balance after |
|---:|---|---:|---:|---:|---:|---:|
| 1 | 2027-01-31 | 31 | 2,052.27 | 91.73 | 1,960.54 | 10,039.46 |
| 2 | 2027-02-28 | 28 | 2,052.27 | 69.31 | 1,982.96 | 8,056.50 |
| 3 | 2027-03-31 | 31 | 2,052.27 | 61.58 | 1,990.69 | 6,065.81 |
| 4 | 2027-04-30 | 30 | 2,052.27 | 44.87 | 2,007.40 | 4,058.41 |
| 5 | 2027-05-31 | 31 | 2,052.27 | 31.02 | 2,021.25 | 2,037.16 |
| 6 | 2027-06-30 | 30 | 2,052.23 | 15.07 | 2,037.16 | 0.00 |

The borrower pays the first instalment on time, the second one late and not in full, and then pays the loan off:

| Payment | Days | Fees | Interest | Principal | Principal left |
|---|---:|---:|---:|---:|---:|
| 2027-01-31: 2,052.27 | 31 | 0.00 | 91.73 | 1,960.54 | 10,039.46 |
| 2027-03-15: 2,000.00 | 43 | 102.61 | 106.45 | 1,790.94 | 8,248.52 |
| 2027-03-31: 1,500.00 | 16 | 0.00 | 32.54 | 1,467.46 | 6,781.06 |
| 2027-04-10: 6,814.50 (payoff quote) | 20 | 0.00 | 33.44 | 6,781.06 | 0.00 |

- The second instalment was due on 02-28 and its grace period ended on 03-10. The fee of 5 % x 2,052.27 = 102.61 is
  charged on 03-11. Interest is 10,039.46 x 9 % x 43 / 365 = 106.45.
- On 04-10 the borrower asks for a quote good through 04-20. It includes 20 days of interest since 03-31, 33.44, at
  1.6720 a day.
- Paying it on 04-10 costs the 10 days up to 04-20 as well. A quote for the same day would have been 6,797.78.
- The third instalment is 604.54 short, and its late fee would come on 04-11. The quote leaves it out: it only has
  the fees due on the day it is made, and it stays a fixed offer until it expires.

In total 12,366.77 was paid: 12,000.00 principal, 264.16 interest and 102.61 in fees.

## From a request to a credited loan

```mermaid
stateDiagram-v2
    [*] --> PENDING: POST /loans/{id}/payments
    PENDING --> SUBMITTED: payment-api has it
    SUBMITTED --> COMPLETED: PaymentCompleted (loan credited)
    SUBMITTED --> FAILED: PaymentFailed (loan unchanged)
    PENDING --> FAILED: refused, or never reached
    PENDING --> UNKNOWN: may exist, can't ask again
    COMPLETED --> [*]
    FAILED --> [*]
```

1. **Accept.** One transaction locks the loan, checks the amount against today's payoff and stores the payment as
   PENDING, together with the exact JSON to send.
2. **Submit.** A worker claims the payment (`FOR UPDATE SKIP LOCKED`, with a one-minute lease) and calls
   `POST /payments` outside any transaction. The loan payment's id is the `Idempotency-Key`.
3. **Settle.** `payment.events` says how it ended. The inbox row, the allocation and the new balance commit in one
   transaction.

**The day that counts is the day of step 1.** Interest and late fees are worked out for that day, also when step 3
happens tomorrow. Nothing else can change the balance in between, because a loan has one payment in flight at a time,
enforced by the unique index `loan_payments_one_in_flight`. If the payment fails, it is as if it was never made: a late
fee that fell due in the meantime is charged.

payment-api asks for card and merchant fields, which a loan payment doesn't have. The card id is `loan-<loan id>`, so
the fraud rules see one loan's payments together. The merchant, category and place come from `loans.merchant.*` and are
always the same. The timestamp is the moment of step 1, in the business time zone. A payment that is larger than usual,
as most payoffs are, may go to review.

## Failure cases

| What happens | Result |
|---|---|
| The app dies before, during or after the call to payment-api | The lease runs out and the same request is sent again. payment-api answers with the same payment. |
| Timeout, 5xx, 409, 429 | Sent again after 2 s, then twice as long each time, up to 5 min. |
| Another 4xx to the first request | FAILED (`PAYMENT_API_REJECTED`). No payment exists. |
| A 4xx after an earlier request got no clear answer, or a 422 | UNKNOWN. The earlier request may have created the payment. |
| No confirmation within 20 h | UNKNOWN if a request may have arrived, FAILED (`PAYMENT_API_UNREACHABLE`) if none did. payment-api forgets the key after 24 h, and the same request would then take the money twice, so the app refuses to start with a window that long. |
| The outcome arrives before the HTTP response is stored | It waits in the inbox and is applied together with the response. An advisory lock on the payment id keeps the two from missing each other. |
| The same event twice, or a contradicting later one | Skipped. A final status never changes. |
| Events of payments that aren't loan payments | Recorded in the inbox and otherwise ignored. |
| An event that can't be read | `payment.events.loan-service.DLT` |
| No event at all (for example, it went to the DLT while the database was down) | Every 15 min, submitted payments are looked up with `GET /payments/{id}`. |
| The payment is in review for a day | It stays SUBMITTED. The loan accepts no other payment until it is decided. |
| A quote is paid on its last day and settles the day after | The loan closes. |
| A payment was applied after the quote was made | 409. The quote is for a balance that no longer exists. |

### Resolving an UNKNOWN payment

It blocks its loan on purpose. Look for the payment in payment-api's database, by card id, amount and time:

```sql
SELECT id, status, amount, created_at FROM payments WHERE card_id = 'loan-<loan id>' ORDER BY created_at;
```

Then, in the `loans` database, do one of these:

```sql
-- It exists: hand its id over. The next status check applies the outcome.
UPDATE loan_payments SET status = 'SUBMITTED', platform_payment_id = '<payments.id>', next_attempt_at = now()
WHERE id = '<loan payment id>' AND status = 'UNKNOWN';

-- It doesn't: no money moved.
UPDATE loan_payments SET status = 'FAILED', failure_reason = 'NOT_IN_PAYMENT_API', finished_at = now()
WHERE id = '<loan payment id>' AND status = 'UNKNOWN';
```
