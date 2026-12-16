package com.reservepay.member.model;

import java.time.Instant;

public record Member(Long id, String email, String passwordHash, String name, String role, Instant createdAt) {
    public static final String ROLE_CUSTOMER = "CUSTOMER";
    public static final String ROLE_OWNER = "OWNER";
    public static final String ROLE_ADMIN = "ADMIN";
}
