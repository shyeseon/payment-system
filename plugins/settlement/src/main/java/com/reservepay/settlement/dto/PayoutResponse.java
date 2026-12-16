package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.Payout;
import java.time.Instant;
import java.time.LocalDate;

public record PayoutResponse(Long id, Long restaurantId, LocalDate payoutDate, Long amount, String status,
                             String failReason, Instant createdAt) {

    public static PayoutResponse from(Payout payout) {
        return new PayoutResponse(payout.id(), payout.restaurantId(), payout.payoutDate(), payout.amount(),
                payout.status(), payout.failReason(), payout.createdAt());
    }
}
