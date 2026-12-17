package com.reservepay.reservation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** totalSeats가 0이면 그 시간대는 예약을 받지 않는다 */
public record UpdateSlotRequest(@NotNull @Min(0) @Max(1000) Integer totalSeats) {}
