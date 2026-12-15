package com.reservepay.order;

import java.time.Instant;

public record Order(Long id, Long memberId, Long restaurantId, Long seatSlotId, Instant slotAt,
                    Integer headcount, Long depositAmount, Integer feeRateBps, String refundRule,
                    String status, String idempotencyKey, Instant holdExpiresAt, String confirmedBy,
                    Boolean autoPay, Instant createdAt, Instant updatedAt) {

    public static final String PENDING_PAYMENT = "PENDING_PAYMENT";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String CANCELED = "CANCELED";
    public static final String EXPIRED = "EXPIRED";
    public static final String PAYMENT_FAILED = "PAYMENT_FAILED";
    public static final String AWAITING_CONFIRM = "AWAITING_CONFIRM";
    public static final String VISITED = "VISITED";
    public static final String NO_SHOW = "NO_SHOW";
}
