package com.reservepay.pgfake.dto;

import jakarta.validation.constraints.NotBlank;

public record FaultRequest(@NotBlank String channel, boolean on) {}
