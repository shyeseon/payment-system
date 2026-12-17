package com.reservepay.reservation.dto;

import jakarta.validation.constraints.NotNull;

public record RestaurantPolicyRequest(@NotNull Integer depositPerPerson, @NotNull Boolean autoPayEnabled) {}
