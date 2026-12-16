package com.reservepay.pgfake.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CheckoutRequest(@NotBlank String paymentKey, @NotNull Long amount, String simulate) {}
