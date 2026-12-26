package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.PayoffQuote;
import com.gopi.payments.loan.service.LoanPaymentService;
import com.gopi.payments.loan.service.LoanPaymentService.Accepted;
import com.gopi.payments.loan.service.LoanService;
import com.gopi.payments.loan.service.PayoffQuoteService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/loans")
public class LoanController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final LoanService loans;
    private final LoanPaymentService payments;
    private final PayoffQuoteService quotes;

    public LoanController(LoanService loans, LoanPaymentService payments, PayoffQuoteService quotes) {
        this.loans = loans;
        this.payments = payments;
        this.quotes = quotes;
    }

    @PostMapping
    public ResponseEntity<LoanResponse> create(@Valid @RequestBody CreateLoanRequest r) {
        LoanResponse loan = LoanResponse.from(loans.create(r.borrowerAccountId(), r.servicingAccountId(), r.currency(),
                r.principal(), r.annualRatePercent(), r.termMonths(), r.firstDueDate()));
        return ResponseEntity.created(URI.create("/loans/" + loan.loanId())).body(loan);
    }

    @GetMapping("/{id}")
    public LoanResponse get(@PathVariable UUID id) {
        return LoanResponse.from(loans.get(id));
    }

    @GetMapping("/{id}/schedule")
    public ScheduleResponse schedule(@PathVariable UUID id) {
        return new ScheduleResponse(id, loans.get(id).loan().account().schedule());
    }

    /**
     * 201: the payment is stored and will be sent to payment-api. It has not moved any money yet, and can still fail;
     * GET /loans/{id}/payments shows how it went.
     */
    @PostMapping("/{id}/payments")
    public ResponseEntity<CreateLoanPaymentResponse> pay(@PathVariable UUID id,
                                                         @RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
                                                         @Valid @RequestBody CreateLoanPaymentRequest request) {
        Accepted accepted = payments.accept(id, idempotencyKey, request.amount(), request.payoffQuoteId());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/loans/" + id + "/payments"));
        if (accepted.replayed()) {
            response.header(IDEMPOTENT_REPLAYED, "true");
        }
        return response.body(CreateLoanPaymentResponse.from(accepted.payment()));
    }

    /** Oldest first. */
    @GetMapping("/{id}/payments")
    public List<LoanPaymentResponse> payments(@PathVariable UUID id) {
        return payments.list(id).stream().map(LoanPaymentResponse::from).toList();
    }

    @PostMapping("/{id}/payoff-quotes")
    @ResponseStatus(HttpStatus.CREATED)
    public PayoffQuoteResponse quote(@PathVariable UUID id, @Valid @RequestBody PayoffQuoteRequest request) {
        PayoffQuote quote = quotes.quote(id, request.goodThrough());
        return PayoffQuoteResponse.from(quote);
    }
}
