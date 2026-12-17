package com.reservepay.settlement.dto;

import jakarta.validation.constraints.NotBlank;

/** note: 보류를 푸는 이유. 감사 기록에 남는다 */
public record ReleaseRequest(@NotBlank String note) {}
