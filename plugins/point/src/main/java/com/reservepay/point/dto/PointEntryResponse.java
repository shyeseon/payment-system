package com.reservepay.point.dto;

import com.reservepay.point.model.PointEntry;
import java.time.Instant;

public record PointEntryResponse(Long id, Long memberId, String kind, Long amount, String refType, Long refId,
                                 Instant createdAt) {

    public static PointEntryResponse from(PointEntry pointEntry) {
        return new PointEntryResponse(pointEntry.id(), pointEntry.memberId(), pointEntry.kind(),
                pointEntry.amount(), pointEntry.refType(), pointEntry.refId(), pointEntry.createdAt());
    }
}
