package com.gopi.payments.loan.service;

import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanAccount;
import com.gopi.payments.loan.domain.LoanTerms;
import com.gopi.payments.loan.repo.LoanPaymentRepository;
import com.gopi.payments.loan.repo.LoanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Creates and reads loans. A new loan is a record of money already lent: paying it out to the borrower is not this
 * service's job, only collecting it back is.
 */
@Service
public class LoanService {

    /** A loan, today's date to value it on, and the payment that is on its way for it, if any. */
    public record LoanView(Loan loan, LocalDate today, Optional<UUID> paymentInFlight) {}

    private final LoanRepository loans;
    private final LoanPaymentRepository payments;
    private final BusinessClock clock;
    private final LoansProperties properties;

    public LoanService(LoanRepository loans, LoanPaymentRepository payments, BusinessClock clock,
                       LoansProperties properties) {
        this.loans = loans;
        this.payments = payments;
        this.clock = clock;
        this.properties = properties;
    }

    /** Interest runs from today, in the business time zone. */
    @Transactional
    public LoanView create(UUID borrowerAccountId, UUID servicingAccountId, String currency, BigDecimal principal,
                           BigDecimal annualRatePercent, int termMonths, LocalDate firstDueDate) {
        if (borrowerAccountId.equals(servicingAccountId)) {
            throw new InvalidLoanRequestException("borrowerAccountId and servicingAccountId must differ");
        }
        Instant now = clock.now();
        LocalDate today = clock.dateOf(now);
        LoanTerms terms = new LoanTerms(principal, annualRatePercent, termMonths, today, firstDueDate,
                properties.lateFeePercent(), properties.graceDays());
        Loan loan = new Loan(UUID.randomUUID(), borrowerAccountId, servicingAccountId, currency,
                LoanAccount.open(terms), 0, now, null);
        loans.insert(loan);
        return new LoanView(loan, today, Optional.empty());
    }

    /**
     * REPEATABLE READ because a loan is read with several queries: a payment applied between two of them must not
     * give a balance that never existed.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public LoanView get(UUID id) {
        Loan loan = loans.find(id).orElseThrow(() -> new LoanNotFoundException(id));
        return new LoanView(loan, clock.dateOf(clock.now()), payments.inFlight(id));
    }
}
