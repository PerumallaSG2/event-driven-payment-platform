package com.gopi.payments.loan.repo;

import com.gopi.payments.loan.domain.PayoffQuote;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PayoffQuoteRepository {

    private final JdbcClient jdbc;

    public PayoffQuoteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(PayoffQuote q) {
        jdbc.sql("""
                        INSERT INTO payoff_quotes (id, loan_id, amount, principal, interest, fees, per_diem, quoted_on,
                            good_through, expires_at, loan_version, created_at)
                        VALUES (:id, :loan, :amount, :principal, :interest, :fees, :perDiem, :quotedOn, :goodThrough,
                            :expiresAt, :loanVersion, :createdAt)
                        """)
                .param("id", q.id()).param("loan", q.loanId()).param("amount", q.amount())
                .param("principal", q.principal()).param("interest", q.interest()).param("fees", q.fees())
                .param("perDiem", q.perDiem()).param("quotedOn", q.quotedOn()).param("goodThrough", q.goodThrough())
                .param("expiresAt", Timestamp.from(q.expiresAt())).param("loanVersion", q.loanVersion())
                .param("createdAt", Timestamp.from(q.createdAt()))
                .update();
    }

    public Optional<PayoffQuote> find(UUID id, UUID loanId) {
        return jdbc.sql("""
                        SELECT id, loan_id, amount, principal, interest, fees, per_diem, quoted_on, good_through,
                               expires_at, loan_version, created_at
                        FROM payoff_quotes WHERE id = :id AND loan_id = :loan
                        """)
                .param("id", id).param("loan", loanId)
                .query((rs, n) -> new PayoffQuote(rs.getObject("id", UUID.class), rs.getObject("loan_id", UUID.class),
                        rs.getBigDecimal("amount"), rs.getBigDecimal("principal"), rs.getBigDecimal("interest"),
                        rs.getBigDecimal("fees"), rs.getBigDecimal("per_diem"),
                        rs.getObject("quoted_on", LocalDate.class), rs.getObject("good_through", LocalDate.class),
                        rs.getTimestamp("expires_at").toInstant(), rs.getLong("loan_version"),
                        rs.getTimestamp("created_at").toInstant()))
                .optional();
    }
}
