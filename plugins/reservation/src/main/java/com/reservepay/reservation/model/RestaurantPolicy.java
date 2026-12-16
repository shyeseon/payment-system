package com.reservepay.reservation.model;

import java.time.Instant;

public record RestaurantPolicy(Long id, Long restaurantId, Integer depositPerPerson, Instant createdAt) {}
