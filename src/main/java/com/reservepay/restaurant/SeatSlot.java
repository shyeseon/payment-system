package com.reservepay.restaurant;

import java.time.Instant;

public record SeatSlot(Long id, Long restaurantId, Instant slotAt, Integer totalSeats, Integer reservedCount) {}
