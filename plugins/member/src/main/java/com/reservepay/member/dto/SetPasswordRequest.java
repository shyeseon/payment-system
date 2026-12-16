package com.reservepay.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SetPasswordRequest(@NotBlank @Pattern(regexp = "\\d{6}") String password, String currentPassword) {}
