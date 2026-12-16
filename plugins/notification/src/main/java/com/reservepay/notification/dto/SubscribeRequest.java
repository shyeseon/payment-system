package com.reservepay.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubscribeRequest(@NotBlank @Size(max = 500) String endpoint,
                               @NotBlank @Size(max = 2000) String subscriptionJson) {}
