package com.reservepay.restaurant;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Kst;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/restaurants")
public class RestaurantController {

    private final RestaurantMapper restaurantMapper;

    public RestaurantController(RestaurantMapper restaurantMapper) {
        this.restaurantMapper = restaurantMapper;
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return restaurantMapper.findAll().stream().map(r -> {
            RestaurantPolicy policy = restaurantMapper.findCurrentPolicy(r.id());
            return Map.<String, Object>of(
                    "id", r.id(), "name", r.name(),
                    "depositPerPerson", policy == null ? 0 : policy.depositPerPerson());
        }).toList();
    }

    @GetMapping("/{id}/slots")
    public List<Map<String, Object>> slots(@PathVariable Long id,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (restaurantMapper.findById(id) == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Instant from = date.atStartOfDay(Kst.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(Kst.ZONE).toInstant();
        return restaurantMapper.findSlots(id, from, to).stream().map(s -> Map.<String, Object>of(
                "slotId", s.id(),
                "slotAt", s.slotAt().toString(),
                "totalSeats", s.totalSeats(),
                "remainingSeats", s.totalSeats() - s.reservedCount())).toList();
    }
}
