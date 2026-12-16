package com.reservepay.reservation.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.reservation.service.OrderBatch;
import com.reservepay.reservation.service.OrderService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 운영자: 확정 정정, 주문 정리 작업 수동 실행 — 명세 2장 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminOrderController {

    private final OrderService orderService;
    private final OrderBatch orderBatch;

    public AdminOrderController(OrderService orderService, OrderBatch orderBatch) {
        this.orderService = orderService;
        this.orderBatch = orderBatch;
    }

    @PostMapping("/batch/order-sweep")
    public Map<String, Object> runOrderSweep() {
        return orderBatch.dailyOrderSweep();
    }

    @PostMapping("/orders/{id}/revert-confirm")
    public Map<String, Object> revertConfirm(@PathVariable Long id, HttpServletRequest request) {
        return orderService.revertConfirm(AuthFilter.requireMember(request).id(), id);
    }
}
