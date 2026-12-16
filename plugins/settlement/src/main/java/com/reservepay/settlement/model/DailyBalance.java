package com.reservepay.settlement.model;

import java.time.Instant;
import java.time.LocalDate;

public record DailyBalance(Long id, LocalDate balanceDate, Long prevBalance, Long paidIn, Long refunded,
                           Long pointIn, Long paidOut, Long feeOut, Long expectedBalance, Long actualBalance,
                           Boolean matched, Instant createdAt) {}
