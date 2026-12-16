package com.reservepay.settlement.model;

import java.time.Instant;
import java.time.LocalDate;

public record Ledger(Long id, Long restaurantId, Long orderId, Long paymentId, String entryType,
                     Long grossAmount, Long feeAmount, Long netAmount, LocalDate eventDate, LocalDate dueDate,
                     String status, Long payoutId, Instant createdAt) {}
