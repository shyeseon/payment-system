package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.MonthlyRow;

public record MonthlySettlementResponse(Long restaurantId, String entryType, Long grossSum, Long feeSum,
                                        Long netSum, Long entryCount) {

    public static MonthlySettlementResponse from(MonthlyRow monthlyRow) {
        return new MonthlySettlementResponse(monthlyRow.restaurantId(), monthlyRow.entryType(),
                monthlyRow.grossSum(), monthlyRow.feeSum(), monthlyRow.netSum(), monthlyRow.entryCount());
    }
}
