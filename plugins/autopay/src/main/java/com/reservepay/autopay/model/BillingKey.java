package com.reservepay.autopay.model;

import java.time.Instant;

public record BillingKey(Long id, Long memberId, String pgChannel, String billingKeyEnc, String cardLabel,
                         String status, String blockReason, Instant createdAt) {}
