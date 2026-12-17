package com.reservepay.settlement.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.settlement.dto.MonthlyStatementResponse;
import com.reservepay.settlement.dto.StatementResponse;
import com.reservepay.settlement.model.MonthlyStatement;
import com.reservepay.settlement.model.Statement;
import com.reservepay.settlement.service.StatementService;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 정산서 조회와 내려받기. 사장님은 자기 식당, 운영자는 모든 식당 — 명세 2장, 16.6 */
@RestController
@RequestMapping("/api/v1")
public class StatementController {

    private final StatementService statementService;

    public StatementController(StatementService statementService) {
        this.statementService = statementService;
    }

    @GetMapping("/owner/payouts/{id}/statement")
    public StatementResponse ownerStatement(@PathVariable Long id, HttpServletRequest request) {
        return StatementResponse.from(forOwner(id, request));
    }

    @GetMapping("/owner/payouts/{id}/statement.csv")
    public ResponseEntity<byte[]> ownerCsv(@PathVariable Long id, HttpServletRequest request) {
        return csv(forOwner(id, request));
    }

    @GetMapping("/admin/payouts/{id}/statement")
    public StatementResponse adminStatement(@PathVariable Long id) {
        return StatementResponse.from(statementService.find(id));
    }

    @GetMapping("/admin/payouts/{id}/statement.csv")
    public ResponseEntity<byte[]> adminCsv(@PathVariable Long id) {
        return csv(statementService.find(id));
    }

    /** month: yyyy-MM */
    @GetMapping("/owner/settlements/monthly")
    public MonthlyStatementResponse ownerMonthly(@RequestParam YearMonth month, HttpServletRequest request) {
        return MonthlyStatementResponse.from(monthlyForOwner(month, request));
    }

    @GetMapping("/owner/settlements/monthly.csv")
    public ResponseEntity<byte[]> ownerMonthlyCsv(@RequestParam YearMonth month, HttpServletRequest request) {
        return csv(monthlyForOwner(month, request));
    }

    @GetMapping("/admin/restaurants/{id}/settlements/monthly")
    public MonthlyStatementResponse adminMonthly(@PathVariable Long id, @RequestParam YearMonth month) {
        return MonthlyStatementResponse.from(statementService.findMonthly(id, month));
    }

    @GetMapping("/admin/restaurants/{id}/settlements/monthly.csv")
    public ResponseEntity<byte[]> adminMonthlyCsv(@PathVariable Long id, @RequestParam YearMonth month) {
        return csv(statementService.findMonthly(id, month));
    }

    private MonthlyStatement monthlyForOwner(YearMonth month, HttpServletRequest request) {
        return statementService.findMonthlyForOwner(AuthFilter.requireMember(request).id(), month);
    }

    private Statement forOwner(Long id, HttpServletRequest request) {
        return statementService.findForOwner(AuthFilter.requireMember(request).id(), id);
    }

    private static ResponseEntity<byte[]> csv(Statement s) {
        return csv(s.number(), StatementService.toCsv(s));
    }

    private static ResponseEntity<byte[]> csv(MonthlyStatement s) {
        return csv("settlement-" + s.restaurantId() + "-" + s.month(), StatementService.toCsv(s));
    }

    private static ResponseEntity<byte[]> csv(String name, String body) {
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(name + ".csv").build().toString())
                .body(body.getBytes(StandardCharsets.UTF_8));
    }
}
