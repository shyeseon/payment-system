package com.reservepay.reservation.model;

import java.time.Instant;

public record Order(Long id, Long memberId, Long restaurantId, Long seatSlotId, Instant slotAt,
                    Integer headcount, Long depositAmount, Integer feeRateBps, String refundRule, String status,
                    String idempotencyKey, Instant holdExpiresAt, String confirmedBy, Boolean autoPay,
                    Instant createdAt, Instant updatedAt) {}
