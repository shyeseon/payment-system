package com.reservepay.member.model;

import java.time.Instant;

public record PayPassword(Long memberId, String passwordHash, Integer failCount, Boolean locked,
                          Instant updatedAt) {}
