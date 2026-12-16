package com.reservepay.pgfake.dto;

import jakarta.validation.constraints.NotBlank;

public record IssueBillingKeyRequest(@NotBlank String cardLabel, String simulate) {}
