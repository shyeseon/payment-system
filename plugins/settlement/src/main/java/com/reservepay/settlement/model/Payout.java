package com.reservepay.settlement.model;

import java.time.Instant;
import java.time.LocalDate;

public record Payout(Long id, Long restaurantId, LocalDate payoutDate, Long amount, String status,
                     String failReason, Instant createdAt) {}
