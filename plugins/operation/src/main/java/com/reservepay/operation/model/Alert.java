package com.reservepay.operation.model;

import java.time.Instant;

public record Alert(Long id, String alertKey, String message, String status, Integer occurrences,
                    Instant createdAt, Instant lastSeenAt, Instant resolvedAt, Long resolvedBy) {}
