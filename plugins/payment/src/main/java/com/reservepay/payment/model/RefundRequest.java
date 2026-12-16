package com.reservepay.payment.model;

import java.time.Instant;

public record RefundRequest(Long id, Long orderId, Long paymentId, String refundKey, Long amount, String reason,
                            String status, Integer retryCount, Instant nextRetryAt, Instant doneAt,
                            Instant createdAt) {
    public static final String REQUESTED = "REQUESTED";
    public static final String RETRY_WAIT = "RETRY_WAIT";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";
}
