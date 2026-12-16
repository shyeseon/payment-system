package com.reservepay.reservation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.reservation.dto.CancelRequest;
import com.reservepay.reservation.dto.CreateOrderRequest;
import com.reservepay.reservation.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
@Validated
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody @Validated CreateOrderRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return orderService.create(member.id(), req.slotId(), req.headcount(), req.idempotencyKey(),
                req.method() == null ? "CARD" : req.method(), Boolean.TRUE.equals(req.autoPay()));
    }

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @RequestBody @Validated CancelRequest req,
                                      HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return orderService.cancel(member.id(), id, req.refundKey());
    }

    @GetMapping("/my")
    public List<Map<String, Object>> my(HttpServletRequest request) {
        return orderService.myOrders(AuthFilter.requireMember(request).id());
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id, HttpServletRequest request) {
        return orderService.detail(AuthFilter.requireMember(request).id(), id);
    }
}
