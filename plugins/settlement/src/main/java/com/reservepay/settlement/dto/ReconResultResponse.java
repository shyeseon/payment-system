package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.ReconResult;
import java.time.Instant;
import java.time.LocalDate;

public record ReconResultResponse(Long id, LocalDate reconDate, String recordType, String paymentKey,
                                  String pgTxId, String status, String detail, Boolean resolved,
                                  Instant createdAt) {

    public static ReconResultResponse from(ReconResult reconResult) {
        return new ReconResultResponse(reconResult.id(), reconResult.reconDate(), reconResult.recordType(),
                reconResult.paymentKey(), reconResult.pgTxId(), reconResult.status(), reconResult.detail(),
                reconResult.resolved(), reconResult.createdAt());
    }
}
