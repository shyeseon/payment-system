package com.reservepay.autopay.model;

import java.time.Instant;

public record AutoPayRequest(Long id, Long orderId, Long restaurantId, Long memberId, Long amount,
                             Long pointAmount, Long cardAmount, String status, Long paymentId,
                             Long billingKeyId, String failReason, Instant expiresAt, Instant decidedAt,
                             Instant createdAt, Instant updatedAt) {

    public static final String PENDING_APPROVAL = "PENDING_APPROVAL";
    public static final String CHARGING = "CHARGING";
    public static final String PAID = "PAID";
    public static final String DECLINED = "DECLINED";
    public static final String EXPIRED = "EXPIRED";
    public static final String CANCELED = "CANCELED";
    public static final String FAILED = "FAILED";
    public static final String REFUNDED = "REFUNDED";
}
