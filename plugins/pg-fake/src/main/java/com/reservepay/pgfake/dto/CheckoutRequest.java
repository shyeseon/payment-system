package com.reservepay.pgfake.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** installmentMonths: 고객이 고른 할부 개월. 없으면 일시불 */
public record CheckoutRequest(@NotBlank String paymentKey, @NotNull Long amount, String simulate,
                              @Min(0) @Max(12) Integer installmentMonths) {}
