package com.reservepay.settlement.model;

import java.time.Instant;
import java.time.LocalDate;

public record ReconResult(Long id, LocalDate reconDate, String recordType, String paymentKey, String pgTxId,
                          String status, String detail, Boolean resolved, Instant createdAt) {}
