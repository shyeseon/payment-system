package com.reservepay.reservation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.reservation.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 사장님: 예약 목록, 방문·노쇼 확정 — 명세 2장 */
@RestController
@RequestMapping("/api/v1/owner/orders")
public class OwnerOrderController {

    private final OrderService orderService;

    public OwnerOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<Map<String, Object>> orders(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                            HttpServletRequest request) {
        return orderService.ownerOrders(AuthFilter.requireMember(request).id(), date);
    }

    @PostMapping("/{id}/visit")
    public Map<String, Object> visit(@PathVariable Long id, HttpServletRequest request) {
        return orderService.confirmVisitByOwner(AuthFilter.requireMember(request).id(), id);
    }

    @PostMapping("/{id}/noshow")
    public Map<String, Object> noshow(@PathVariable Long id, HttpServletRequest request) {
        return orderService.confirmNoShow(AuthFilter.requireMember(request).id(), id);
    }
}
