package com.reservepay.reservation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RenameRestaurantRequest(@NotBlank @Size(max = 200) String name) {}
