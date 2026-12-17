package com.reservepay.reservation.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** 기간의 매일 같은 시각에 좌석을 연다. 날짜와 시각은 한국 시간 */
public record CreateSlotsRequest(@NotNull LocalDate from, @NotNull LocalDate to,
                                 @NotEmpty @Size(max = 48) List<@NotNull LocalTime> times,
                                 @Min(1) @Max(1000) int totalSeats) {}
