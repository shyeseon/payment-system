package com.reservepay.autopay.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** authKey: 카드 등록창 인증 후 돌려받은 일회성 키. 빌링키 발급은 서버가 하고 화면에는 내려주지 않는다 */
public record RegisterCardRequest(@NotBlank @Size(max = 300) String authKey) {}
