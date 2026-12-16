package com.reservepay.autopay.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record CreateAutoPayRequest(@NotNull Long orderId, @NotNull @Min(100) @Max(10_000_000) Long amount) {}
