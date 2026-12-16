package com.reservepay.payment.dto;

import jakarta.validation.constraints.Size;

/** pgPaymentKey, amount: 결제창이 성공 주소에 붙여 돌려준 값 */
public record ConfirmPaymentRequest(String confirmationToken, @Size(max = 200) String pgPaymentKey, Long amount) {}
