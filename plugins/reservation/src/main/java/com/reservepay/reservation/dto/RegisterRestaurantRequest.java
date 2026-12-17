package com.reservepay.reservation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record RegisterRestaurantRequest(@NotBlank @Size(max = 200) String name,
                                        @NotNull @Valid RestaurantPolicyRequest policy) {}
