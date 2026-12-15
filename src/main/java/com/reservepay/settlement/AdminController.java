package com.reservepay.settlement;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Kst;
import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import com.reservepay.order.BatchJobs;
import com.reservepay.order.Order;
import com.reservepay.order.OrderMapper;
import com.reservepay.payment.RefundMapper;
import com.reservepay.payment.RefundRequest;
import com.reservepay.support.SupportMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 운영자: 대사 결과, 불일치 처리, 지급 실행, 수동 확인 큐, 확정 정정 — 설계서 2장 */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final ReconService reconService;
    private final SettlementService settlementService;
    private final SettlementMapper settlementMapper;
    private final SupportMapper supportMapper;
    private final OrderMapper orderMapper;
    private final RefundMapper refundMapper;
    private final BatchJobs batchJobs;
    private final com.reservepay.member.PayAuthService payAuthService;

    public AdminController(ReconService reconService, SettlementService settlementService,
                           SettlementMapper settlementMapper, SupportMapper supportMapper,
                           OrderMapper orderMapper, RefundMapper refundMapper, BatchJobs batchJobs,
                           com.reservepay.member.PayAuthService payAuthService) {
        this.payAuthService = payAuthService;
        this.reconService = reconService;
        this.settlementService = settlementService;
        this.settlementMapper = settlementMapper;
        this.supportMapper = supportMapper;
        this.orderMapper = orderMapper;
        this.refundMapper = refundMapper;
        this.batchJobs = batchJobs;
    }

    /** 결제 비밀번호 잠금 해제 — 설계서 13.5 */
    @PostMapping("/members/{memberId}/pay-password/unlock")
    public Map<String, Object> unlockPayPassword(@PathVariable Long memberId, HttpServletRequest request) {
        Member admin = AuthFilter.requireMember(request);
        payAuthService.unlock(memberId);
        supportMapper.insertAudit(admin.id(), "PAY_PASSWORD_UNLOCK", "MEMBER", memberId.toString(), null);
        return Map.of("result", "OK");
    }

    // ---- 배치 수동 실행 ----

    @PostMapping("/batch/recon")
    public Map<String, Object> runRecon(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reconService.run(date != null ? date : Kst.today());
    }

    @PostMapping("/batch/payout")
    public Map<String, Object> runPayout(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementService.runPayout(date != null ? date : Kst.today());
    }

    @PostMapping("/batch/balance")
    public SettlementMapper.DailyBalance runBalance(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementService.runDailyBalance(date != null ? date : Kst.today());
    }

    @PostMapping("/batch/order-sweep")
    public Map<String, Object> runOrderSweep() {
        return batchJobs.dailyOrderSweep();
    }

    // ---- 조회 ----

    @GetMapping("/recon")
    public List<SettlementMapper.ReconResult> recon(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementMapper.findReconResults(date);
    }

    @GetMapping("/payouts")
    public List<SettlementMapper.Payout> payouts(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementMapper.findPayoutsOn(date);
    }

    @GetMapping("/balance")
    public SettlementMapper.DailyBalance balance(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return settlementMapper.findDailyBalance(date);
    }

    /** 월 집계 — 설계서 16.6 */
    @GetMapping("/settlements/monthly")
    public List<SettlementMapper.MonthlyRow> monthly(@RequestParam String month) {
        YearMonth ym = YearMonth.parse(month);
        return settlementMapper.monthlyAggregate(ym.atDay(1), ym.atEndOfMonth());
    }

    // ---- 수동 확인 큐 (9.5) ----

    @GetMapping("/manual-reviews")
    public List<SupportMapper.ManualReview> manualReviews(@RequestParam(defaultValue = "OPEN") String status) {
        return supportMapper.findManualReviews(status);
    }

    public record ResolveRequest(String note) {}

    @PostMapping("/manual-reviews/{id}/resolve")
    public Map<String, Object> resolveManualReview(@PathVariable Long id, @RequestBody ResolveRequest req,
                                                   HttpServletRequest request) {
        Member admin = AuthFilter.requireMember(request);
        int updated = supportMapper.resolveManualReview(id, req.note(), admin.id());
        if (updated == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        supportMapper.insertAudit(admin.id(), "MANUAL_REVIEW_RESOLVE", "MANUAL_REVIEW", id.toString(), req.note());
        return Map.of("resolved", true);
    }

    /** 확정 정정: 운영자만, 감사 기록 — 설계서 4.3 */
    @PostMapping("/orders/{id}/revert-confirm")
    public Map<String, Object> revertConfirm(@PathVariable Long id, HttpServletRequest request) {
        Member admin = AuthFilter.requireMember(request);
        Order order = orderMapper.findById(id);
        if (order == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (Order.VISITED.equals(order.status())) {
            // 방문 확정 환불이 이미 나간 건은 자동 정정 불가 → 수동 처리
            boolean refunded = refundMapper.findByOrder(id).stream()
                    .anyMatch(r -> RefundRequest.DONE.equals(r.status()));
            if (refunded) {
                throw new ApiException(ErrorCode.RSV_2004, Map.of("reason", "환불 완료 건은 수동 처리 필요"));
            }
        } else if (!Order.NO_SHOW.equals(order.status())) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        settlementMapper.deletePendingByOrder(id); // 아직 지급 전인 위약금 원장 회수
        int updated = orderMapper.transition(id, order.status(), Order.AWAITING_CONFIRM);
        supportMapper.insertAudit(admin.id(), "CONFIRM_REVERT", "ORDER", id.toString(),
                order.status() + " -> AWAITING_CONFIRM");
        supportMapper.insertHistory(id, null, "CONFIRM_REVERTED", order.status(), Order.AWAITING_CONFIRM, "ADMIN", null);
        return Map.of("orderId", id, "status", Order.AWAITING_CONFIRM, "reverted", updated > 0);
    }

    /** 대사 데모: 불일치 주입 — 설계서 16.3 (목 데이터에 불일치를 심음) */
    @PostMapping("/demo/inject-discrepancies")
    public Map<String, Object> injectDiscrepancies(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        LocalDate d = date != null ? date : Kst.today();
        int mismatch = settlementMapper.injectAmountMismatch(d);
        int cancelMissing = settlementMapper.injectCancelMissing(d);
        Long bogus = settlementMapper.injectOnlyPg(d);
        return Map.of("date", d.toString(), "amountMismatch", mismatch, "cancelMissing", cancelMissing,
                "onlyPgInserted", bogus != null);
    }
}
