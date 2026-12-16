package com.reservepay.reservation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateOrderRequest(@NotNull Long slotId,
                                 @Min(1) @Max(20) int headcount,
                                 @NotBlank @Size(max = 64) String idempotencyKey,
                                 @Pattern(regexp = "CARD|EASY_PAY") String method,
                                 Boolean autoPay) {}
