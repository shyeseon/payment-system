package com.reservepay.operation.dto;

import com.reservepay.operation.model.ManualReview;
import java.time.Instant;

public record ManualReviewResponse(Long id, String kind, String refType, Long refId, String reason,
                                   String status, String actionNote, Long resolvedBy, Instant createdAt,
                                   Instant resolvedAt) {

    public static ManualReviewResponse from(ManualReview manualReview) {
        return new ManualReviewResponse(manualReview.id(), manualReview.kind(), manualReview.refType(),
                manualReview.refId(), manualReview.reason(), manualReview.status(), manualReview.actionNote(),
                manualReview.resolvedBy(), manualReview.createdAt(), manualReview.resolvedAt());
    }
}
