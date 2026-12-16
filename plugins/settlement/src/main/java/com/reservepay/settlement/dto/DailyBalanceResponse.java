package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.DailyBalance;
import java.time.Instant;
import java.time.LocalDate;

public record DailyBalanceResponse(Long id, LocalDate balanceDate, Long prevBalance, Long paidIn, Long refunded,
                                   Long pointIn, Long paidOut, Long feeOut, Long expectedBalance,
                                   Long actualBalance, Boolean matched, Instant createdAt) {

    public static DailyBalanceResponse from(DailyBalance dailyBalance) {
        return new DailyBalanceResponse(dailyBalance.id(), dailyBalance.balanceDate(),
                dailyBalance.prevBalance(), dailyBalance.paidIn(), dailyBalance.refunded(),
                dailyBalance.pointIn(), dailyBalance.paidOut(), dailyBalance.feeOut(),
                dailyBalance.expectedBalance(), dailyBalance.actualBalance(), dailyBalance.matched(),
                dailyBalance.createdAt());
    }
}
