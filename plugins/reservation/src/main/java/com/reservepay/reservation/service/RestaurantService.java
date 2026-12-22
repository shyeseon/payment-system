package com.reservepay.reservation.service;

import com.reservepay.contracts.SeatCounter;
import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.RestaurantPolicy;
import com.reservepay.reservation.service.RestaurantCache.SlotRow;
import com.reservepay.reservation.service.RestaurantCache.Slots;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** 식당과 좌석 조회. 목록과 시간대는 캐시에서, 남은 좌석은 좌석 카운터에서 읽는다 — 명세 8장 */
@Service
public class RestaurantService {

    private final RestaurantMapper restaurantMapper;
    private final RestaurantCache restaurantCache;
    private final SeatCounter seatCounter;

    public RestaurantService(RestaurantMapper restaurantMapper, RestaurantCache restaurantCache,
                             ObjectProvider<SeatCounter> seatCounter) {
        this.restaurantMapper = restaurantMapper;
        this.restaurantCache = restaurantCache;
        this.seatCounter = seatCounter.getIfAvailable(() -> SeatCounter.NONE);
    }

    public List<Map<String, Object>> list() {
        return restaurantCache.list(() -> restaurantMapper.findAll().stream().map(r -> {
            RestaurantPolicy policy = restaurantMapper.findCurrentPolicy(r.id());
            return Map.<String, Object>of(
                    "id", r.id(), "name", r.name(),
                    "depositPerPerson", policy == null ? 0 : policy.depositPerPerson(),
                    "autoPayEnabled", policy == null || policy.autoPayEnabled());
        }).toList());
    }

    public List<Map<String, Object>> slots(Long restaurantId, LocalDate date) {
        Slots slots = restaurantCache.slots(restaurantId, date, () -> loadSlots(restaurantId, date));
        Map<Long, Integer> counters = seatCounter.remaining(slots.rows().stream().map(SlotRow::id).toList());
        return slots.rows().stream().map(s -> {
            int inDb = s.totalSeats() - s.reservedCount();
            Integer counted = counters.get(s.id());
            if (counted == null && slots.fromDb()) {
                seatCounter.seed(s.id(), inDb); // 방금 읽은 값일 때만 채운다. 캐시의 값은 최대 1분 전 것
            }
            int remaining = counted == null ? inDb : Math.clamp(counted, 0, s.totalSeats());
            return Map.<String, Object>of(
                    "slotId", s.id(),
                    "slotAt", s.slotAt(),
                    "totalSeats", s.totalSeats(),
                    "remainingSeats", remaining);
        }).toList();
    }

    private List<SlotRow> loadSlots(Long restaurantId, LocalDate date) {
        if (restaurantMapper.findById(restaurantId) == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Instant from = date.atStartOfDay(Kst.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(Kst.ZONE).toInstant();
        return restaurantMapper.findSlots(restaurantId, from, to).stream()
                .map(s -> new SlotRow(s.id(), s.slotAt().toString(), s.totalSeats(), s.reservedCount())).toList();
    }
}
