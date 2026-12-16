package com.reservepay.payment;

import java.time.Instant;
import java.time.LocalDate;

public record Payment(Long id, String paymentKey, Long orderId, String kind, String method,
                      Long amount, Long remainingCancelable, String status,
                      String pgChannel, String pgTxId, Instant approvedAt, LocalDate captureDate,
                      String confirmingReason, Instant confirmDeadline, Instant nextRequeryAt,
                      Integer requeryCount, String rawResponse, Instant createdAt, Instant updatedAt,
                      String pgPaymentKey) {

    public static final String KIND_DEPOSIT = "DEPOSIT";
    public static final String KIND_MEAL = "MEAL";


    public static final String PENDING = "PENDING";
    public static final String CONFIRMING = "CONFIRMING";
    public static final String APPROVED = "APPROVED";
    public static final String PARTIAL_CANCELED = "PARTIAL_CANCELED";
    public static final String CANCELED = "CANCELED";
    public static final String FAILED = "FAILED";

    public PgClient.PgRef pgRef() {
        return new PgClient.PgRef(paymentKey, pgPaymentKey);
    }
}
