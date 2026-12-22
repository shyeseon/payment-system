package com.reservepay.pgfake.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** installmentMonths: 고객이 고른 할부 개월. 없으면 일시불. channel: 주문에 정해진 채널, 없으면 첫 가짜 채널 */
public record CheckoutRequest(String channel, @NotBlank String paymentKey, @NotNull Long amount, String simulate,
                              @Min(0) @Max(12) Integer installmentMonths) {}
