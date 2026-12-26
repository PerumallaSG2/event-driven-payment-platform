package com.gopi.payments.loan.submission;

import com.gopi.payments.loan.domain.Loan;
import com.gopi.payments.loan.domain.LoanPayment;
import com.gopi.payments.loan.service.BusinessClock;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Builds the body of payment-api's {@code POST /payments}. It is built once, when the payment is accepted, and stored:
 * payment-api answers 422 if a retry's body differs, and a timestamp or a changed setting would make it differ.
 */
@Component
public class PaymentRequests {

    /** payment-api's {@code CreatePaymentRequest}, field by field. */
    record Body(UUID payerAccountId, UUID merchantAccountId, BigDecimal amount, String currency, String cardId,
                String merchant, String merchantCategory, String city, double latitude, double longitude,
                String timestamp) {}

    private final MerchantProperties merchant;
    private final BusinessClock clock;
    private final ObjectMapper objectMapper;

    public PaymentRequests(MerchantProperties merchant, BusinessClock clock, ObjectMapper objectMapper) {
        this.merchant = merchant;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    /**
     * There is no card, so the loan stands in for it: fraud-detection's per-card rules then see one loan's payments
     * together, and a person can find them in payment-api by {@code card_id}.
     */
    public String bodyFor(Loan loan, LoanPayment payment) {
        return objectMapper.writeValueAsString(new Body(loan.borrowerAccountId(), loan.servicingAccountId(),
                payment.amount(), loan.currency(), "loan-" + loan.id(), merchant.name(), merchant.category(),
                merchant.city(), merchant.latitude(), merchant.longitude(),
                clock.localTimeOf(payment.createdAt()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
    }
}
