package com.reservepay.member.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignupRequest(@Email @NotBlank String email,
                            @Size(min = 8, max = 72) String password,
                            @NotBlank String name,
                            @Pattern(regexp = "CUSTOMER|OWNER") String role) {}
