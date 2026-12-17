package com.reservepay.reservation.service;

import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.RestaurantPolicy;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 식당과 좌석 조회 */
@Service
public class RestaurantService {

    private final RestaurantMapper restaurantMapper;

    public RestaurantService(RestaurantMapper restaurantMapper) {
        this.restaurantMapper = restaurantMapper;
    }

    public List<Map<String, Object>> list() {
        return restaurantMapper.findAll().stream().map(r -> {
            RestaurantPolicy policy = restaurantMapper.findCurrentPolicy(r.id());
            return Map.<String, Object>of(
                    "id", r.id(), "name", r.name(),
                    "depositPerPerson", policy == null ? 0 : policy.depositPerPerson(),
                    "autoPayEnabled", policy == null || policy.autoPayEnabled());
        }).toList();
    }

    public List<Map<String, Object>> slots(Long restaurantId, LocalDate date) {
        if (restaurantMapper.findById(restaurantId) == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Instant from = date.atStartOfDay(Kst.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(Kst.ZONE).toInstant();
        return restaurantMapper.findSlots(restaurantId, from, to).stream().map(s -> Map.<String, Object>of(
                "slotId", s.id(),
                "slotAt", s.slotAt().toString(),
                "totalSeats", s.totalSeats(),
                "remainingSeats", s.totalSeats() - s.reservedCount())).toList();
    }
}
