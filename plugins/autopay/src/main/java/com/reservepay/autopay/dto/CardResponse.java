package com.reservepay.autopay.dto;

import com.reservepay.autopay.model.BillingKey;

public record CardResponse(Long id, String cardLabel, String status, String blockReason) {

    public static CardResponse from(BillingKey key) {
        return new CardResponse(key.id(), key.cardLabel(), key.status(), key.blockReason());
    }
}
