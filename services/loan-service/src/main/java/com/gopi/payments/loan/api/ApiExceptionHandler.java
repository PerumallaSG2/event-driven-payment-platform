package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.InvalidLoanException;
import com.gopi.payments.loan.domain.OverpaymentException;
import com.gopi.payments.loan.service.IdempotencyKeyInFlightException;
import com.gopi.payments.loan.service.IdempotencyKeyReusedException;
import com.gopi.payments.loan.service.InvalidLoanRequestException;
import com.gopi.payments.loan.service.LoanClosedException;
import com.gopi.payments.loan.service.LoanNotFoundException;
import com.gopi.payments.loan.service.PaymentInFlightException;
import com.gopi.payments.loan.service.PayoffQuoteAmountException;
import com.gopi.payments.loan.service.PayoffQuoteNotFoundException;
import com.gopi.payments.loan.service.PayoffQuoteNotUsableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Every error is an RFC 9457 ProblemDetail. The base class covers bad JSON, failed bean validation, a missing header
 * and bad path variables (400); the handlers below map this service's own exceptions.
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler({InvalidLoanRequestException.class, InvalidLoanException.class})
    ProblemDetail invalid(RuntimeException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    @ExceptionHandler({LoanNotFoundException.class, PayoffQuoteNotFoundException.class})
    ProblemDetail notFound(RuntimeException e) {
        return problem(HttpStatus.NOT_FOUND, "Not found", e.getMessage());
    }

    @ExceptionHandler(LoanClosedException.class)
    ProblemDetail closed(LoanClosedException e) {
        return problem(HttpStatus.CONFLICT, "Loan closed", e.getMessage());
    }

    @ExceptionHandler(PaymentInFlightException.class)
    ProblemDetail paymentInFlight(PaymentInFlightException e) {
        return problem(HttpStatus.CONFLICT, "Payment in progress", e.getMessage());
    }

    @ExceptionHandler(PayoffQuoteNotUsableException.class)
    ProblemDetail quoteNotUsable(PayoffQuoteNotUsableException e) {
        return problem(HttpStatus.CONFLICT, "Payoff quote not usable", e.getMessage());
    }

    @ExceptionHandler(PayoffQuoteAmountException.class)
    ProblemDetail quoteAmount(PayoffQuoteAmountException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Not the quoted amount", e.getMessage());
    }

    @ExceptionHandler(OverpaymentException.class)
    ProblemDetail overpayment(OverpaymentException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Overpayment", e.getMessage()
                + " today. To pay a payoff quote, send its payoffQuoteId");
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ProblemDetail keyReused(IdempotencyKeyReusedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency-Key reused", e.getMessage());
    }

    @ExceptionHandler(IdempotencyKeyInFlightException.class)
    ResponseEntity<ProblemDetail> inFlight(IdempotencyKeyInFlightException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem(HttpStatus.CONFLICT, "Request in progress", e.getMessage()));
    }

    /** Anything unexpected: logged here, and the client gets no stack trace or SQL. */
    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception e) {
        log.error("Unhandled error", e);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "An unexpected error occurred");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
