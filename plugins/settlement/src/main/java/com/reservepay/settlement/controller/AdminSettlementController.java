package com.reservepay.settlement.controller;

import com.reservepay.core.common.Kst;
import com.reservepay.settlement.dto.DailyBalanceResponse;
import com.reservepay.settlement.dto.MonthlySettlementResponse;
import com.reservepay.settlement.dto.PayoutResponse;
import com.reservepay.settlement.dto.ReconResultResponse;
import com.reservepay.settlement.model.DailyBalance;
import com.reservepay.settlement.service.ReconService;
import com.reservepay.settlement.service.SettlementService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 운영자: 대사, 지급, 잔액 확인의 실행과 조회 — 명세 2장 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminSettlementController {

    private final ReconService reconService;
    private final SettlementService settlementService;

    public AdminSettlementController(ReconService reconService, SettlementService settlementService) {
        this.reconService = reconService;
        this.settlementService = settlementService;
    }

    // ---- 배치 수동 실행 ----

    @PostMapping("/batch/recon")
    public Map<String, Object> runRecon(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reconService.run(orToday(date));
    }

    @PostMapping("/batch/payout")
    public Map<String, Object> runPayout(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementService.runPayout(orToday(date));
    }

    @PostMapping("/batch/balance")
    public DailyBalanceResponse runBalance(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return DailyBalanceResponse.from(settlementService.runDailyBalance(orToday(date)));
    }

    // ---- 조회 ----

    @GetMapping("/recon")
    public List<ReconResultResponse> recon(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reconService.results(date).stream().map(ReconResultResponse::from).toList();
    }

    @GetMapping("/payouts")
    public List<PayoutResponse> payouts(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementService.payouts(date).stream().map(PayoutResponse::from).toList();
    }

    @GetMapping("/balance")
    public DailyBalanceResponse balance(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        DailyBalance balance = settlementService.dailyBalance(date);
        return balance == null ? null : DailyBalanceResponse.from(balance);
    }

    @GetMapping("/settlements/monthly")
    public List<MonthlySettlementResponse> monthly(@RequestParam String month) {
        return settlementService.monthly(YearMonth.parse(month)).stream().map(MonthlySettlementResponse::from).toList();
    }

    @PostMapping("/demo/inject-discrepancies")
    public Map<String, Object> injectDiscrepancies(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reconService.injectDiscrepancies(orToday(date));
    }

    private static LocalDate orToday(LocalDate date) {
        return date != null ? date : Kst.today();
    }
}
