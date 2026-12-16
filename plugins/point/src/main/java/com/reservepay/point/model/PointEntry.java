package com.reservepay.point.model;

import java.time.Instant;

public record PointEntry(Long id, Long memberId, String kind, Long amount, String refType, Long refId,
                         Instant createdAt) {}
