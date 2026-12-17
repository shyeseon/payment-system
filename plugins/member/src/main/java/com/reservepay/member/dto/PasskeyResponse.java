package com.reservepay.member.dto;

import com.reservepay.member.model.Passkey;
import java.time.Instant;

public record PasskeyResponse(Long id, String label, Instant createdAt, Instant lastUsedAt) {

    public static PasskeyResponse from(Passkey passkey) {
        return new PasskeyResponse(passkey.id(), passkey.label(), passkey.createdAt(), passkey.lastUsedAt());
    }
}
