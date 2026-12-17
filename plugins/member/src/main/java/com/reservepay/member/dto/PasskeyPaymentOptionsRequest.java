package com.reservepay.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PasskeyPaymentOptionsRequest(@NotBlank @Pattern(regexp = "ORDER|AUTO_PAY") String targetType,
                                           @NotNull Long targetId, @NotNull Long amount) {}
