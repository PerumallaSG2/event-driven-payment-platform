package com.gopi.payments.loan.repo;

import com.gopi.payments.loan.domain.Allocation;
import com.gopi.payments.loan.domain.LoanPayment;
import com.gopi.payments.loan.domain.LoanPaymentStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Every status change is conditional on the status it starts from; the caller learns whether it matched. */
@Repository
public class LoanPaymentRepository {

    private static final String SELECT = """
            SELECT id, loan_id, amount, effective_date, payoff_quote_id, status, platform_payment_id, failure_reason,
                   fees_paid, interest_paid, principal_paid, created_at, finished_at
            FROM loan_payments
            """;
    private static final int MAX_ERROR = 500;

    private final JdbcClient jdbc;

    public LoanPaymentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Takes the client's Idempotency-Key for the rest of the transaction; false if another transaction has it. A
     * crash can't leave it locked. (Two keys with the same 64-bit hash would only make one of them retry.)
     */
    public boolean tryLockKey(String key) {
        return jdbc.sql("SELECT pg_try_advisory_xact_lock(hashtextextended(:key, 1))")
                .param("key", key)
                .query((rs, n) -> rs.getBoolean(1))
                .single();
    }

    public Optional<LoanPayment> findByKey(String key) {
        return jdbc.sql(SELECT + "WHERE idempotency_key = :key").param("key", key)
                .query((rs, n) -> payment(rs)).optional();
    }

    public Optional<LoanPayment> find(UUID id) {
        return jdbc.sql(SELECT + "WHERE id = :id").param("id", id).query((rs, n) -> payment(rs)).optional();
    }

    public Optional<LoanPayment> findByPlatformId(UUID platformPaymentId) {
        return jdbc.sql(SELECT + "WHERE platform_payment_id = :id").param("id", platformPaymentId)
                .query((rs, n) -> payment(rs)).optional();
    }

    public List<LoanPayment> byLoan(UUID loanId) {
        return jdbc.sql(SELECT + "WHERE loan_id = :loan ORDER BY created_at, id").param("loan", loanId)
                .query((rs, n) -> payment(rs)).list();
    }

    public Optional<UUID> inFlight(UUID loanId) {
        return jdbc.sql("SELECT id FROM loan_payments "
                        + "WHERE loan_id = :loan AND status IN ('PENDING', 'SUBMITTED', 'UNKNOWN')")
                .param("loan", loanId)
                .query(UUID.class)
                .optional();
    }

    /** Due at once: the worker submits it on its next run. */
    public void insert(LoanPayment p, String idempotencyKey, String requestBody) {
        jdbc.sql("""
                        INSERT INTO loan_payments (id, loan_id, idempotency_key, amount, effective_date, payoff_quote_id,
                            status, request_body, next_attempt_at, created_at)
                        VALUES (:id, :loan, :key, :amount, :effectiveDate, :quote, 'PENDING', :body, :createdAt,
                            :createdAt)
                        """)
                .param("id", p.id()).param("loan", p.loanId()).param("key", idempotencyKey)
                .param("amount", p.amount()).param("effectiveDate", p.effectiveDate())
                .param("quote", p.payoffQuoteId()).param("body", requestBody)
                .param("createdAt", Timestamp.from(p.createdAt()))
                .update();
    }

    /**
     * Takes one due payment and pushes its next attempt to {@code leaseUntil}, in one statement: no lock is held during
     * the HTTP call, and if the app dies then, the payment is due again when the lease runs out. SKIP LOCKED: several
     * instances never take the same one.
     */
    public Optional<Claim> claimNext(Instant now, Instant leaseUntil) {
        return jdbc.sql("""
                        WITH due AS MATERIALIZED (
                            SELECT id FROM loan_payments
                            WHERE status IN ('PENDING', 'SUBMITTED') AND next_attempt_at <= :now
                            ORDER BY next_attempt_at LIMIT 1
                            FOR UPDATE SKIP LOCKED)
                        UPDATE loan_payments p
                        SET attempts = p.attempts + 1, next_attempt_at = :leaseUntil,
                            first_sent_at = COALESCE(p.first_sent_at, CAST(:now AS timestamptz))
                        FROM due WHERE p.id = due.id
                        RETURNING p.id, p.loan_id, p.status, p.platform_payment_id, p.request_body, p.attempts,
                            p.first_sent_at, p.created_at
                        """)
                .param("now", Timestamp.from(now)).param("leaseUntil", Timestamp.from(leaseUntil))
                .query((rs, n) -> new Claim(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
                        LoanPaymentStatus.valueOf(rs.getString("status")),
                        rs.getObject("platform_payment_id", UUID.class), rs.getString("request_body"),
                        rs.getInt("attempts"), now, rs.getTimestamp("first_sent_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }

    /**
     * payment-api has the payment. Any worker's answer is good, also a late one: payment-api gives the same id to
     * every request with this key. False if that was recorded already.
     */
    public boolean submitted(UUID id, UUID platformPaymentId, Instant nextCheck) {
        return jdbc.sql("""
                        UPDATE loan_payments
                        SET status = 'SUBMITTED', platform_payment_id = :platformId, next_attempt_at = :nextCheck,
                            last_error = NULL
                        WHERE id = :id AND status IN ('PENDING', 'UNKNOWN')
                        """)
                .param("id", id).param("platformId", platformPaymentId)
                .param("nextCheck", Timestamp.from(nextCheck))
                .update() == 1;
    }

    /**
     * Tries again later. With {@code neverReached} this request certainly didn't get to payment-api, so if it was the
     * first one, nothing has been sent yet.
     */
    public boolean retryLater(Claim claim, Instant at, String error, boolean neverReached) {
        return jdbc.sql("""
                        UPDATE loan_payments
                        SET next_attempt_at = :at, last_error = :error,
                            first_sent_at = CASE WHEN :unsent THEN NULL ELSE first_sent_at END
                        WHERE id = :id AND status = :status AND attempts = :attempts
                        """)
                .param("at", Timestamp.from(at)).param("error", truncate(error))
                .param("unsent", neverReached && !claim.maybeSentBefore())
                .param("id", claim.id()).param("status", claim.status().name()).param("attempts", claim.attempts())
                .update() == 1;
    }

    /** payment-api certainly has no such payment: no money can move. */
    public boolean refused(Claim claim, String reason, String error, Instant now) {
        return jdbc.sql("""
                        UPDATE loan_payments
                        SET status = 'FAILED', failure_reason = :reason, last_error = :error, finished_at = :now
                        WHERE id = :id AND status = 'PENDING' AND attempts = :attempts
                        """)
                .param("reason", reason).param("error", truncate(error)).param("now", Timestamp.from(now))
                .param("id", claim.id()).param("attempts", claim.attempts())
                .update() == 1;
    }

    /** payment-api may have the payment, but it is too late or useless to ask again. */
    public boolean unknown(Claim claim, String error) {
        return jdbc.sql("""
                        UPDATE loan_payments SET status = 'UNKNOWN', last_error = :error
                        WHERE id = :id AND status = 'PENDING' AND attempts = :attempts
                        """)
                .param("error", truncate(error)).param("id", claim.id()).param("attempts", claim.attempts())
                .update() == 1;
    }

    /** The caller holds the loan's row lock and checked that the payment is SUBMITTED. */
    public void complete(UUID id, Allocation allocation, Instant now) {
        requireOne(id, jdbc.sql("""
                        UPDATE loan_payments
                        SET status = 'COMPLETED', fees_paid = :fees, interest_paid = :interest,
                            principal_paid = :principal, finished_at = :now
                        WHERE id = :id AND status = 'SUBMITTED'
                        """)
                .param("fees", allocation.fees()).param("interest", allocation.interest())
                .param("principal", allocation.principal()).param("now", Timestamp.from(now)).param("id", id)
                .update());
    }

    /** As {@link #complete}, for a payment that moved no money. */
    public void fail(UUID id, String reason, Instant now) {
        requireOne(id, jdbc.sql("""
                        UPDATE loan_payments SET status = 'FAILED', failure_reason = :reason, finished_at = :now
                        WHERE id = :id AND status = 'SUBMITTED'
                        """)
                .param("reason", reason).param("now", Timestamp.from(now)).param("id", id)
                .update());
    }

    private static void requireOne(UUID id, int updated) {
        if (updated != 1) {
            throw new IllegalStateException("loan payment " + id + " is not SUBMITTED");
        }
    }

    private static String truncate(String error) {
        return error.length() <= MAX_ERROR ? error : error.substring(0, MAX_ERROR);
    }

    private static LoanPayment payment(ResultSet rs) throws SQLException {
        BigDecimal fees = rs.getBigDecimal("fees_paid");
        Allocation allocation = fees == null ? null
                : new Allocation(fees, rs.getBigDecimal("interest_paid"), rs.getBigDecimal("principal_paid"));
        Timestamp finishedAt = rs.getTimestamp("finished_at");
        return new LoanPayment(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
                rs.getBigDecimal("amount"), rs.getObject("effective_date", LocalDate.class),
                rs.getObject("payoff_quote_id", UUID.class), LoanPaymentStatus.valueOf(rs.getString("status")),
                rs.getObject("platform_payment_id", UUID.class), rs.getString("failure_reason"), allocation,
                rs.getTimestamp("created_at").toInstant(), finishedAt == null ? null : finishedAt.toInstant());
    }
}
