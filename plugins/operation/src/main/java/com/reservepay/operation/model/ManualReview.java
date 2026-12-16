package com.reservepay.operation.model;

import java.time.Instant;

public record ManualReview(Long id, String kind, String refType, Long refId, String reason, String status,
                           String actionNote, Long resolvedBy, Instant createdAt, Instant resolvedAt) {}
