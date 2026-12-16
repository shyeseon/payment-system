package com.reservepay.reservation.model;

import java.time.Instant;

public record Restaurant(Long id, Long ownerMemberId, String name, Instant createdAt) {}
