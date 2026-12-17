package com.reservepay.pgfake.model;

import java.time.Instant;

public record FakePgPayment(Long id, String pgChannel, String pgTxId, String paymentKey, Long amount,
                            Long canceledAmount, String status, Instant approvedAt,
                            Integer installmentMonths) {}
