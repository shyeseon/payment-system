package com.reservepay.reservation.model;

import java.time.Instant;

public record SeatSlot(Long id, Long restaurantId, Instant slotAt, Integer totalSeats, Integer reservedCount) {}
