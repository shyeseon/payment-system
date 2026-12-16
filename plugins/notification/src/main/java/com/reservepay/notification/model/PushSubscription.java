package com.reservepay.notification.model;

import java.time.Instant;

public record PushSubscription(Long id, Long memberId, String endpoint, String subJson, Instant createdAt) {}
