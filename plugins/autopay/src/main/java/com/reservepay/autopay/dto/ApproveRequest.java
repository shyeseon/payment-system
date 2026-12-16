package com.reservepay.autopay.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ApproveRequest(@NotNull @Min(0) Long pointAmount, String confirmationToken) {}
