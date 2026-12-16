package com.reservepay.settlement.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.settlement.service.SettlementService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 사장님: 정산 조회 — 명세 2장 */
@RestController
@RequestMapping("/api/v1/owner/settlements")
public class OwnerSettlementController {

    private final SettlementService settlementService;

    public OwnerSettlementController(SettlementService settlementService) {
        this.settlementService = settlementService;
    }

    @GetMapping
    public Map<String, Object> settlements(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           HttpServletRequest request) {
        return settlementService.ownerSettlements(AuthFilter.requireMember(request).id(), from, to);
    }
}
