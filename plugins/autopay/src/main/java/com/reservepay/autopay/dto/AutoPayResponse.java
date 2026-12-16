package com.reservepay.autopay.dto;

import com.reservepay.autopay.model.AutoPayRequest;
import java.time.Instant;

public record AutoPayResponse(Long id, Long orderId, Long restaurantId, Long memberId, Long amount,
                              Long pointAmount, Long cardAmount, String status, Long paymentId,
                              Long billingKeyId, String failReason, Instant expiresAt, Instant decidedAt,
                              Instant createdAt, Instant updatedAt) {

    public static AutoPayResponse from(AutoPayRequest autoPayRequest) {
        return new AutoPayResponse(autoPayRequest.id(), autoPayRequest.orderId(), autoPayRequest.restaurantId(),
                autoPayRequest.memberId(), autoPayRequest.amount(), autoPayRequest.pointAmount(),
                autoPayRequest.cardAmount(), autoPayRequest.status(), autoPayRequest.paymentId(),
                autoPayRequest.billingKeyId(), autoPayRequest.failReason(), autoPayRequest.expiresAt(),
                autoPayRequest.decidedAt(), autoPayRequest.createdAt(), autoPayRequest.updatedAt());
    }
}
