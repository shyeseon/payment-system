package com.reservepay.member.dto;

import jakarta.validation.constraints.NotBlank;

/** password: 결제 비밀번호. 로그인만 가로챈 사람이 자기 패스키를 등록하지 못하게 한다 */
public record PasskeyOptionsRequest(@NotBlank String password) {}
