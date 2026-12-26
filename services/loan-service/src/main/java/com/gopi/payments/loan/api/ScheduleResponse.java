package com.gopi.payments.loan.api;

import com.gopi.payments.loan.domain.Instalment;

import java.util.List;
import java.util.UUID;

/**
 * The schedule agreed at the start. Interest and principal are what they come to if every instalment is paid on its
 * due date; {@code days} is what each row's interest is based on. Paying earlier or later changes the split.
 */
public record ScheduleResponse(UUID loanId, List<Instalment> instalments) {
}
