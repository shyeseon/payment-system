package com.reservepay.settlement.model;

import java.time.LocalDate;

public record PgRecord(Long id, String pgChannel, String recordType, String pgTxId, String paymentKey,
                       Long amount, LocalDate settledDate) {}
