package com.reservepay.notification.model;

import java.time.Instant;

public record Notification(Long id, Long memberId, String channel, String title, String body, String status,
                           String link, Integer attempts, Instant createdAt) {}
