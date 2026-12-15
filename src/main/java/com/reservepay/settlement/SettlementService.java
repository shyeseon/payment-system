package com.reservepay.settlement;

import com.reservepay.common.Kst;
import com.reservepay.order.Order;
import com.reservepay.order.RefundPolicy;
import com.reservepay.support.SupportMapper;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);
    private static final int PAYOUT_DELAY_BUSINESS_DAYS = 2; // 2영업일 뒤 지급 (16.2 #4)

    private final SettlementMapper settlementMapper;
    private final SupportMapper supportMapper;
    private final com.reservepay.point.PointMapper pointMapper;
    private final double payoutFailRate;
    private final SecureRandom random = new SecureRandom();

    public SettlementService(SettlementMapper settlementMapper, SupportMapper supportMapper,
                             com.reservepay.point.PointMapper pointMapper,
                             @Value("${reservepay.payout.fail-rate:0.05}") double payoutFailRate) {
        this.settlementMapper = settlementMapper;
        this.supportMapper = supportMapper;
        this.pointMapper = pointMapper;
        this.payoutFailRate = payoutFailRate;
    }

    /** 위약금 원장 기록: 노쇼·늦은 취소 — 설계서 16.1 */
    @Transactional
    public void addPenaltyLedger(Order order, Long paymentId, String entryType, long gross) {
        if (gross <= 0) {
            return;
        }
        long fee = RefundPolicy.fee(gross, order.feeRateBps());
        LocalDate eventDate = Kst.today();
        try {
            settlementMapper.insertLedger(order.restaurantId(), order.id(), paymentId, entryType,
                    gross, fee, gross - fee, eventDate, Kst.addBusinessDays(eventDate, PAYOUT_DELAY_BUSINESS_DAYS));
        } catch (DuplicateKeyException ignored) {
            // 같은 주문에 같은 종류 원장은 한 번만 (멱등)
        }
    }

    /**
     * 자동결제(식사비) 정산 원장 — 설계서 16.1. 수수료율은 위약금과 동일(20.1 미정 → 권장값).
     * 트랜잭션을 걸지 않는다: 유니크 충돌 후 같은 트랜잭션에서 수동 큐 INSERT를 하면 중단된 트랜잭션이라 실패한다
     */
    public void addAutoPaymentLedger(Order order, Long paymentId, long gross) {
        long fee = RefundPolicy.fee(gross, order.feeRateBps());
        LocalDate eventDate = Kst.today();
        try {
            settlementMapper.insertLedger(order.restaurantId(), order.id(), paymentId, "AUTO_PAYMENT",
                    gross, fee, gross - fee, eventDate, Kst.addBusinessDays(eventDate, PAYOUT_DELAY_BUSINESS_DAYS));
        } catch (DuplicateKeyException e) {
            // 같은 주문에 자동결제 원장이 이미 지급·보류 상태로 남은 경우: 자동 보정 없이 수동 (16.3 원칙)
            supportMapper.insertManualReview("SETTLE_ADJUST", "ORDER", order.id(),
                    "자동결제 원장 중복: 금액 " + gross + "원 수동 정산 필요");
        }
    }

    /** 지급 실행: 가짜 이체, 실패율 5% — 설계서 16.4 */
    @Transactional
    public Map<String, Object> runPayout(LocalDate date) {
        List<SettlementMapper.Ledger> due = settlementMapper.findDuePending(date);
        Map<Long, List<SettlementMapper.Ledger>> byRestaurant = new LinkedHashMap<>();
        due.forEach(l -> byRestaurant.computeIfAbsent(l.restaurantId(), k -> new ArrayList<>()).add(l));

        int done = 0;
        int failed = 0;
        for (Map.Entry<Long, List<SettlementMapper.Ledger>> e : byRestaurant.entrySet()) {
            long amount = e.getValue().stream().mapToLong(SettlementMapper.Ledger::netAmount).sum();
            boolean fail = random.nextDouble() < payoutFailRate;
            if (fail) {
                settlementMapper.insertPayout(e.getKey(), date, amount, "FAILED", "가짜 이체 실패 (시뮬레이션)");
                failed++; // 원장은 PENDING 유지 → 다음 지급 실행에서 재처리 (16.4)
            } else {
                Long payoutId = settlementMapper.insertPayout(e.getKey(), date, amount, "DONE", null);
                settlementMapper.markLedgersPaid(e.getValue().stream().map(SettlementMapper.Ledger::id).toList(), payoutId);
                done++;
            }
        }
        supportMapper.insertAudit(null, "PAYOUT_RUN", "PAYOUT", date.toString(),
                "done=" + done + ", failed=" + failed + ", ledgers=" + due.size());
        log.info("payout run date={} done={} failed={}", date, done, failed);
        return Map.of("date", date.toString(), "restaurants", byRestaurant.size(), "done", done, "failed", failed);
    }

    /**
     * 보관 금액 잔액 대사 — 설계서 16.5.
     * 2단계 확장: 포인트 사용분은 지급 재원을 우리가 충당하므로 유입(point_in)으로 더한다
     */
    @Transactional
    public SettlementMapper.DailyBalance runDailyBalance(LocalDate date) {
        LocalDate prevDate = date.minusDays(1);
        SettlementMapper.DailyBalance prevRow = settlementMapper.findDailyBalance(prevDate);
        long prev = prevRow != null ? prevRow.expectedBalance()
                : settlementMapper.totalPaidInUntil(prevDate) + pointMapper.pointInUntil(prevDate)
                  - settlementMapper.totalRefundedUntil(prevDate)
                  - settlementMapper.totalPaidOutUntil(prevDate) - settlementMapper.totalFeeOutUntil(prevDate);

        long paidIn = settlementMapper.totalPaidInUntil(date) - settlementMapper.totalPaidInUntil(prevDate);
        long refunded = settlementMapper.totalRefundedUntil(date) - settlementMapper.totalRefundedUntil(prevDate);
        long pointIn = pointMapper.pointInUntil(date) - pointMapper.pointInUntil(prevDate);
        long paidOut = settlementMapper.paidOutOn(date);
        long feeOut = settlementMapper.feeOutOn(date);
        long expected = prev + paidIn + pointIn - refunded - paidOut - feeOut;

        long actual = settlementMapper.totalPaidInUntil(date) + pointMapper.pointInUntil(date)
                - settlementMapper.totalRefundedUntil(date)
                - settlementMapper.totalPaidOutUntil(date) - settlementMapper.totalFeeOutUntil(date);

        boolean matched = expected == actual;
        settlementMapper.upsertDailyBalance(date, prev, paidIn, refunded, pointIn, paidOut, feeOut,
                expected, actual, matched);
        if (!matched) {
            supportMapper.insertManualReview("BALANCE_MISMATCH", "DAILY_BALANCE", 0L,
                    date + " 기대 " + expected + " 실제 " + actual);
        }
        return settlementMapper.findDailyBalance(date);
    }
}
