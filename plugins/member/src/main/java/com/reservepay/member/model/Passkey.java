package com.reservepay.member.model;

import java.time.Instant;

public record Passkey(Long id, Long memberId, String credentialId, String publicKey, Integer algorithm,
                      Long signCount, String label, Instant createdAt, Instant lastUsedAt) {}
