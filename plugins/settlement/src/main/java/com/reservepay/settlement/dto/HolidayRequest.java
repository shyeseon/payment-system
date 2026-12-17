package com.reservepay.settlement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record HolidayRequest(@NotBlank @Size(max = 100) String name) {}
