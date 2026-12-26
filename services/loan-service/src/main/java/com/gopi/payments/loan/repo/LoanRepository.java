package com.gopi.payments.loan.repo;

import com.gopi.payments.loan.domain.Applied;
import com.gopi.payments.loan.domain.Instalment;
import com.gopi.payments.loan.domain.LateFee;
import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanAccount;
import com.gopi.payments.loan.domain.LoanStatus;
import com.gopi.payments.loan.domain.LoanTerms;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Loans with their schedule and late fees. Callers run it in a transaction. */
@Repository
public class LoanRepository {

    private final JdbcClient jdbc;

    public LoanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Loan loan) {
        LoanAccount a = loan.account();
        LoanTerms t = a.terms();
        jdbc.sql("""
                        INSERT INTO loans (id, borrower_account_id, servicing_account_id, currency, principal,
                            annual_rate_percent, term_months, start_date, first_due_date, late_fee_percent, grace_days,
                            status, principal_outstanding, interest_outstanding, fees_outstanding, total_paid,
                            accrued_through, version, created_at)
                        VALUES (:id, :borrower, :servicing, :currency, :principal, :rate, :term, :start, :firstDue,
                            :lateFeePercent, :graceDays, 'ACTIVE', :outstanding, :interest, :fees, :paid, :accruedThrough,
                            :version, :createdAt)
                        """)
                .param("id", loan.id()).param("borrower", loan.borrowerAccountId())
                .param("servicing", loan.servicingAccountId()).param("currency", loan.currency())
                .param("principal", t.principal()).param("rate", t.annualRatePercent()).param("term", t.termMonths())
                .param("start", t.startDate()).param("firstDue", t.firstDueDate())
                .param("lateFeePercent", t.lateFeePercent()).param("graceDays", t.graceDays())
                .param("outstanding", a.principal()).param("interest", a.interest()).param("fees", a.fees())
                .param("paid", a.received()).param("accruedThrough", a.accruedThrough())
                .param("version", loan.version()).param("createdAt", Timestamp.from(loan.createdAt()))
                .update();
        for (Instalment i : a.schedule()) {
            jdbc.sql("""
                            INSERT INTO instalments (loan_id, number, due_date, days, amount, interest, principal,
                                unpaid_interest, balance_after)
                            VALUES (:loan, :number, :dueDate, :days, :amount, :interest, :principal, :unpaidInterest,
                                :balanceAfter)
                            """)
                    .param("loan", loan.id()).param("number", i.number()).param("dueDate", i.dueDate())
                    .param("days", i.days()).param("amount", i.amount()).param("interest", i.interest())
                    .param("principal", i.principal()).param("unpaidInterest", i.unpaidInterest())
                    .param("balanceAfter", i.balanceAfter())
                    .update();
        }
    }

    public Optional<Loan> find(UUID id) {
        return load("SELECT * FROM loans WHERE id = :id", id);
    }

    /**
     * Row-locks the loan. Accepting a payment, applying one and making a quote all start here, so the balance they
     * read can't change under them.
     */
    public Optional<Loan> lock(UUID id) {
        return load("SELECT * FROM loans WHERE id = :id FOR UPDATE", id);
    }

    /** Stores the balance after a payment, and the late fees charged with it. The caller holds the row lock. */
    public void apply(Loan loan, Applied applied, LocalDate paidOn) {
        LoanAccount after = applied.after();
        for (LateFee fee : applied.newLateFees()) {
            jdbc.sql("INSERT INTO late_fees (loan_id, instalment, amount, charged_on) "
                            + "VALUES (:loan, :instalment, :amount, :chargedOn)")
                    .param("loan", loan.id()).param("instalment", fee.instalment()).param("amount", fee.amount())
                    .param("chargedOn", fee.chargedOn())
                    .update();
        }
        int updated = jdbc.sql("""
                        UPDATE loans
                        SET status = :status, principal_outstanding = :principal, interest_outstanding = :interest,
                            fees_outstanding = :fees, total_paid = :paid, accrued_through = :accruedThrough,
                            closed_on = :closedOn, version = version + 1
                        WHERE id = :id AND version = :version
                        """)
                .param("status", (after.closed() ? LoanStatus.CLOSED : LoanStatus.ACTIVE).name())
                .param("principal", after.principal()).param("interest", after.interest()).param("fees", after.fees())
                .param("paid", after.received()).param("accruedThrough", after.accruedThrough())
                .param("closedOn", after.closed() ? paidOn : null)
                .param("id", loan.id()).param("version", loan.version())
                .update();
        if (updated != 1) {
            throw new IllegalStateException("loan " + loan.id() + " changed without its row lock");
        }
    }

    private Optional<Loan> load(String sql, UUID id) {
        return jdbc.sql(sql).param("id", id).query((rs, n) -> loanRow(rs)).optional()
                .map(loan -> withSchedule(loan, instalments(id), lateFeesCharged(id)));
    }

    private List<Instalment> instalments(UUID loanId) {
        return jdbc.sql("""
                        SELECT number, due_date, days, amount, interest, principal, unpaid_interest, balance_after
                        FROM instalments WHERE loan_id = :loan ORDER BY number
                        """)
                .param("loan", loanId)
                .query((rs, n) -> new Instalment(rs.getInt("number"), rs.getObject("due_date", LocalDate.class),
                        rs.getInt("days"), rs.getBigDecimal("amount"), rs.getBigDecimal("interest"),
                        rs.getBigDecimal("principal"), rs.getBigDecimal("unpaid_interest"),
                        rs.getBigDecimal("balance_after")))
                .list();
    }

    private Set<Integer> lateFeesCharged(UUID loanId) {
        return new HashSet<>(jdbc.sql("SELECT instalment FROM late_fees WHERE loan_id = :loan")
                .param("loan", loanId)
                .query((rs, n) -> rs.getInt("instalment"))
                .list());
    }

    /** The loans row alone; {@link #withSchedule} adds what the other two tables hold. */
    private static Loan loanRow(ResultSet rs) throws SQLException {
        LoanTerms terms = new LoanTerms(rs.getBigDecimal("principal"), rs.getBigDecimal("annual_rate_percent"),
                rs.getInt("term_months"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("first_due_date", LocalDate.class), rs.getBigDecimal("late_fee_percent"),
                rs.getInt("grace_days"));
        LoanAccount account = new LoanAccount(terms, List.of(), rs.getBigDecimal("principal_outstanding"),
                rs.getBigDecimal("interest_outstanding"), rs.getBigDecimal("fees_outstanding"),
                rs.getBigDecimal("total_paid"), rs.getObject("accrued_through", LocalDate.class), Set.of());
        return new Loan(rs.getObject("id", UUID.class), rs.getObject("borrower_account_id", UUID.class),
                rs.getObject("servicing_account_id", UUID.class), rs.getString("currency"), account,
                rs.getLong("version"), rs.getTimestamp("created_at").toInstant(),
                rs.getObject("closed_on", LocalDate.class));
    }

    private static Loan withSchedule(Loan loan, List<Instalment> schedule, Set<Integer> lateFeesCharged) {
        LoanAccount a = loan.account();
        return new Loan(loan.id(), loan.borrowerAccountId(), loan.servicingAccountId(), loan.currency(),
                new LoanAccount(a.terms(), schedule, a.principal(), a.interest(), a.fees(), a.received(),
                        a.accruedThrough(), lateFeesCharged),
                loan.version(), loan.createdAt(), loan.closedOn());
    }
}
