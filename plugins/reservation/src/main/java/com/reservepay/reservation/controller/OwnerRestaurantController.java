package com.reservepay.reservation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.reservation.dto.CreateSlotsRequest;
import com.reservepay.reservation.dto.RegisterRestaurantRequest;
import com.reservepay.reservation.dto.RenameRestaurantRequest;
import com.reservepay.reservation.dto.RestaurantPolicyRequest;
import com.reservepay.reservation.dto.RestaurantSettingsResponse;
import com.reservepay.reservation.dto.UpdateSlotRequest;
import com.reservepay.reservation.service.RestaurantSettingsService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 사장님: 식당 등록, 예약금 정책, 좌석 설정 — 명세 6.4. 좌석 조회는 공개 주소를 쓴다 */
@RestController
@RequestMapping("/api/v1/owner")
public class OwnerRestaurantController {

    private final RestaurantSettingsService settingsService;

    public OwnerRestaurantController(RestaurantSettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @GetMapping("/restaurant")
    public RestaurantSettingsResponse mine(HttpServletRequest request) {
        return settingsService.find(ownerId(request));
    }

    @PostMapping("/restaurant")
    public RestaurantSettingsResponse register(@RequestBody @Validated RegisterRestaurantRequest req,
                                               HttpServletRequest request) {
        return settingsService.register(ownerId(request), req.name(), req.policy());
    }

    @PutMapping("/restaurant")
    public RestaurantSettingsResponse rename(@RequestBody @Validated RenameRestaurantRequest req,
                                             HttpServletRequest request) {
        return settingsService.rename(ownerId(request), req.name());
    }

    @PutMapping("/restaurant/policy")
    public RestaurantSettingsResponse changePolicy(@RequestBody @Validated RestaurantPolicyRequest req,
                                                   HttpServletRequest request) {
        return settingsService.changePolicy(ownerId(request), req);
    }

    @PostMapping("/slots")
    public Map<String, Object> createSlots(@RequestBody @Validated CreateSlotsRequest req, HttpServletRequest request) {
        return settingsService.createSlots(ownerId(request), req.from(), req.to(), req.times(), req.totalSeats());
    }

    @PutMapping("/slots/{id}")
    public Map<String, Object> changeSeats(@PathVariable Long id, @RequestBody @Validated UpdateSlotRequest req,
                                           HttpServletRequest request) {
        return settingsService.changeSeats(ownerId(request), id, req.totalSeats());
    }

    private static Long ownerId(HttpServletRequest request) {
        return AuthFilter.requireMember(request).id();
    }
}
