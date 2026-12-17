package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.Ledger;
import java.time.LocalDate;

public record HeldLedgerResponse(Long id, Long restaurantId, Long orderId, String entryType, Long net,
                                 LocalDate dueDate) {

    public static HeldLedgerResponse from(Ledger l) {
        return new HeldLedgerResponse(l.id(), l.restaurantId(), l.orderId(), l.entryType(), l.netAmount(),
                l.dueDate());
    }
}
