-- A fixed-rate loan: its terms (never change) and its balance as of the last applied payment. Interest and late fees
-- since then are computed when somebody asks, so a loan nobody pays or reads needs no nightly update.
CREATE TABLE loans (
    id                    UUID           PRIMARY KEY,
    borrower_account_id   UUID           NOT NULL,
    servicing_account_id  UUID           NOT NULL,
    currency              VARCHAR(3)     NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    principal             NUMERIC(19, 2) NOT NULL CHECK (principal > 0),
    annual_rate_percent   NUMERIC(7, 4)  NOT NULL CHECK (annual_rate_percent BETWEEN 0 AND 100),
    term_months           INT            NOT NULL CHECK (term_months BETWEEN 1 AND 480),
    start_date            DATE           NOT NULL,
    first_due_date        DATE           NOT NULL,
    late_fee_percent      NUMERIC(5, 2)  NOT NULL CHECK (late_fee_percent >= 0),
    grace_days            INT            NOT NULL CHECK (grace_days >= 0),
    status                VARCHAR(10)    NOT NULL CHECK (status IN ('ACTIVE', 'CLOSED')),
    principal_outstanding NUMERIC(19, 2) NOT NULL CHECK (principal_outstanding >= 0),
    interest_outstanding  NUMERIC(19, 2) NOT NULL CHECK (interest_outstanding >= 0),
    fees_outstanding      NUMERIC(19, 2) NOT NULL CHECK (fees_outstanding >= 0),
    total_paid            NUMERIC(19, 2) NOT NULL CHECK (total_paid >= 0),
    accrued_through       DATE           NOT NULL,   -- interest is included up to this date
    version               BIGINT         NOT NULL,   -- +1 per applied payment; ties a payoff quote to a balance
    created_at            TIMESTAMPTZ    NOT NULL,
    closed_on             DATE,
    CONSTRAINT loans_borrower_not_servicing CHECK (borrower_account_id <> servicing_account_id),
    CONSTRAINT loans_first_due_after_start CHECK (first_due_date > start_date),
    CONSTRAINT loans_principal_only_falls CHECK (principal_outstanding <= principal),
    CONSTRAINT loans_closed_owes_nothing CHECK (
        (status = 'CLOSED') = (principal_outstanding + interest_outstanding + fees_outstanding = 0)),
    CONSTRAINT loans_closed_has_date CHECK ((status = 'CLOSED') = (closed_on IS NOT NULL))
);

-- The schedule agreed at the start. Stored, not recomputed, so a later change to the code can't change old loans.
CREATE TABLE instalments (
    loan_id         UUID           NOT NULL REFERENCES loans (id),
    number          INT            NOT NULL CHECK (number >= 1),
    due_date        DATE           NOT NULL,
    days            INT            NOT NULL CHECK (days > 0),
    amount          NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    interest        NUMERIC(19, 2) NOT NULL CHECK (interest >= 0),
    principal       NUMERIC(19, 2) NOT NULL CHECK (principal >= 0),
    unpaid_interest NUMERIC(19, 2) NOT NULL CHECK (unpaid_interest >= 0),   -- carried to the next instalment
    balance_after   NUMERIC(19, 2) NOT NULL CHECK (balance_after >= 0),
    PRIMARY KEY (loan_id, number),
    CONSTRAINT instalments_parts_add_up CHECK (amount = interest + principal),
    CONSTRAINT instalments_interest_first CHECK (principal = 0 OR unpaid_interest = 0)
);

-- The primary key is the rule: one late fee per instalment.
CREATE TABLE late_fees (
    loan_id    UUID           NOT NULL,
    instalment INT            NOT NULL,
    amount     NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    charged_on DATE           NOT NULL,
    PRIMARY KEY (loan_id, instalment),
    FOREIGN KEY (loan_id, instalment) REFERENCES instalments (loan_id, number)
);

-- A fixed payoff amount, usable until expires_at and only while the loan is still at loan_version.
CREATE TABLE payoff_quotes (
    id           UUID           PRIMARY KEY,
    loan_id      UUID           NOT NULL REFERENCES loans (id),
    amount       NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    principal    NUMERIC(19, 2) NOT NULL CHECK (principal > 0),
    interest     NUMERIC(19, 2) NOT NULL CHECK (interest >= 0),
    fees         NUMERIC(19, 2) NOT NULL CHECK (fees >= 0),
    per_diem     NUMERIC(19, 4) NOT NULL CHECK (per_diem >= 0),
    quoted_on    DATE           NOT NULL,
    good_through DATE           NOT NULL,
    expires_at   TIMESTAMPTZ    NOT NULL,
    loan_version BIGINT         NOT NULL,
    created_at   TIMESTAMPTZ    NOT NULL,
    UNIQUE (id, loan_id),   -- target of loan_payments' foreign key: a quote can only be paid on its own loan
    CONSTRAINT payoff_quotes_parts_add_up CHECK (amount = principal + interest + fees),
    CONSTRAINT payoff_quotes_dates CHECK (good_through >= quoted_on)
);

--   PENDING -> SUBMITTED -> COMPLETED | FAILED
--   PENDING -> FAILED                    (payment-api refused it, or was never reached)
--   PENDING -> UNKNOWN                   (it may exist in payment-api; re-sending is no longer safe)
CREATE TABLE loan_payments (
    id                  UUID           PRIMARY KEY,   -- also the Idempotency-Key towards payment-api
    loan_id             UUID           NOT NULL REFERENCES loans (id),
    idempotency_key     VARCHAR(255)   NOT NULL UNIQUE,   -- the client's
    amount              NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    effective_date      DATE           NOT NULL,
    payoff_quote_id     UUID,
    status              VARCHAR(10)    NOT NULL CHECK (status IN
                            ('PENDING', 'SUBMITTED', 'UNKNOWN', 'COMPLETED', 'FAILED')),
    platform_payment_id UUID           UNIQUE,   -- payment-api's id
    failure_reason      VARCHAR(100),
    fees_paid           NUMERIC(19, 2) CHECK (fees_paid >= 0),
    interest_paid       NUMERIC(19, 2) CHECK (interest_paid >= 0),
    principal_paid      NUMERIC(19, 2) CHECK (principal_paid >= 0),
    -- The exact JSON to send, so that every retry has the same body whatever the configuration says by then
    request_body        TEXT           NOT NULL,
    attempts            INT            NOT NULL DEFAULT 0,   -- claims by the worker: submits and status checks
    first_sent_at       TIMESTAMPTZ,   -- first request that may have reached payment-api
    next_attempt_at     TIMESTAMPTZ    NOT NULL,
    last_error          VARCHAR(500),
    created_at          TIMESTAMPTZ    NOT NULL,
    finished_at         TIMESTAMPTZ,
    FOREIGN KEY (payoff_quote_id, loan_id) REFERENCES payoff_quotes (id, loan_id),
    CONSTRAINT loan_payments_completed_is_allocated CHECK (
        CASE WHEN status = 'COMPLETED'
             THEN fees_paid IS NOT NULL AND interest_paid IS NOT NULL AND principal_paid IS NOT NULL
                  AND fees_paid + interest_paid + principal_paid = amount
             ELSE fees_paid IS NULL AND interest_paid IS NULL AND principal_paid IS NULL END),
    CONSTRAINT loan_payments_failed_has_reason CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL)),
    CONSTRAINT loan_payments_finished CHECK ((status IN ('COMPLETED', 'FAILED')) = (finished_at IS NOT NULL)),
    CONSTRAINT loan_payments_has_platform_id CHECK (
        status NOT IN ('SUBMITTED', 'COMPLETED') OR platform_payment_id IS NOT NULL)
);

-- One payment at a time per loan: with two in flight, neither could know the balance it will be applied to.
CREATE UNIQUE INDEX loan_payments_one_in_flight ON loan_payments (loan_id)
    WHERE status IN ('PENDING', 'SUBMITTED', 'UNKNOWN');
CREATE INDEX loan_payments_by_loan_idx ON loan_payments (loan_id, created_at);
-- The worker only looks at payments it has to submit or check.
CREATE INDEX loan_payments_due_idx ON loan_payments (next_attempt_at) WHERE status IN ('PENDING', 'SUBMITTED');

-- Outcomes already handled, by the event-id header. Unlike the other services' inboxes it keeps what the event said:
-- an outcome can arrive before payment-api's HTTP response told us that the payment is ours, and is looked up here then.
-- Outcomes of other payments stay as unused rows.
CREATE TABLE inbox (
    event_id    UUID         PRIMARY KEY,
    topic       VARCHAR(100) NOT NULL,
    payment_id  UUID         NOT NULL,
    completed   BOOLEAN      NOT NULL,
    reason      VARCHAR(100),
    received_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX inbox_payment_id_idx ON inbox (payment_id);
