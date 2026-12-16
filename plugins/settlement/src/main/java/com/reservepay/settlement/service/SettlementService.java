package com.reservepay.settlement.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.PaymentRecords;
import com.reservepay.contracts.Points;
import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.Reservations.OrderInfo;
import com.reservepay.contracts.Reservations.RestaurantInfo;
import com.reservepay.contracts.SettlementLedger;
import com.reservepay.core.common.Kst;
import com.reservepay.core.common.Money;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.DailyBalance;
import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.MonthlyRow;
import com.reservepay.settlement.model.Payout;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettlementService implements SettlementLedger {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);
    private static final String AUTO_PAYMENT = "AUTO_PAYMENT";
    private static final int PAYOUT_DELAY_BUSINESS_DAYS = 2; // 2영업일 뒤 지급 (16.2 #4)

    private final SettlementMapper settlementMapper;
    private final OperationLog operationLog;
    private final PaymentRecords paymentRecords;
    private final Reservations reservations;
    private final Points points;
    private final double payoutFailRate;
    private final SecureRandom random = new SecureRandom();

    public SettlementService(SettlementMapper settlementMapper, OperationLog operationLog,
                             PaymentRecords paymentRecords, Reservations reservations, ObjectProvider<Points> points,
                             @Value("${reservepay.payout.fail-rate:0.05}") double payoutFailRate) {
        this.settlementMapper = settlementMapper;
        this.operationLog = operationLog;
        this.paymentRecords = paymentRecords;
        this.reservations = reservations;
        this.points = points.getIfAvailable(() -> Points.NONE);
        this.payoutFailRate = payoutFailRate;
    }

    /** 위약금 원장 기록: 노쇼·늦은 취소 — 명세 16.1 */
    @Override
    @Transactional
    public void addPenalty(OrderInfo order, Long paymentId, String entryType, long gross) {
        if (gross <= 0) {
            return;
        }
        long fee = Money.rate(gross, order.feeRateBps());
        LocalDate eventDate = Kst.today();
        try {
            settlementMapper.insertLedger(order.restaurantId(), order.id(), paymentId, entryType,
                    gross, fee, gross - fee, eventDate, BusinessDays.add(eventDate, PAYOUT_DELAY_BUSINESS_DAYS));
        } catch (DuplicateKeyException ignored) {
            // 같은 주문에 같은 종류 원장은 한 번만 (멱등)
        }
    }

    /**
     * 자동결제(식사비) 정산 원장 — 명세 16.1. 수수료율은 위약금과 동일(20.1 미정 → 권장값).
     * 트랜잭션을 걸지 않는다: 유니크 충돌 후 같은 트랜잭션에서 수동 큐 INSERT를 하면 중단된 트랜잭션이라 실패한다
     */
    @Override
    public void addMeal(OrderInfo order, Long paymentId, long gross) {
        long fee = Money.rate(gross, order.feeRateBps());
        LocalDate eventDate = Kst.today();
        try {
            settlementMapper.insertLedger(order.restaurantId(), order.id(), paymentId, AUTO_PAYMENT,
                    gross, fee, gross - fee, eventDate, BusinessDays.add(eventDate, PAYOUT_DELAY_BUSINESS_DAYS));
        } catch (DuplicateKeyException e) {
            // 같은 주문에 자동결제 원장이 이미 지급·보류 상태로 남은 경우: 자동 보정 없이 수동 (16.3 원칙)
            operationLog.review("SETTLE_ADJUST", "ORDER", order.id(),
                    "자동결제 원장 중복: 금액 " + gross + "원 수동 정산 필요");
        }
    }

    @Override
    public boolean cancelMeal(Long orderId) {
        return settlementMapper.deletePendingByOrderAndType(orderId, AUTO_PAYMENT) > 0;
    }

    @Override
    public void cancelPending(Long orderId) {
        settlementMapper.deletePendingByOrder(orderId);
    }

    // ---- 조회 ----

    /** 사장님 화면의 정산 내역 */
    public Map<String, Object> ownerSettlements(Long ownerMemberId, LocalDate from, LocalDate to) {
        RestaurantInfo restaurant = reservations.findRestaurantByOwner(ownerMemberId);
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return Map.of(
                "ledgers", settlementMapper.findLedgers(restaurant.id(), from, to).stream().map(l -> Map.of(
                        "orderId", l.orderId(), "entryType", l.entryType(), "gross", l.grossAmount(),
                        "fee", l.feeAmount(), "net", l.netAmount(), "eventDate", l.eventDate().toString(),
                        "dueDate", l.dueDate().toString(), "status", l.status())).toList(),
                "payouts", settlementMapper.findPayoutsByRestaurant(restaurant.id()).stream().map(p -> Map.of(
                        "payoutDate", p.payoutDate().toString(), "amount", p.amount(), "status", p.status(),
                        "failReason", p.failReason() == null ? "" : p.failReason())).toList());
    }

    public List<Payout> payouts(LocalDate date) {
        return settlementMapper.findPayoutsOn(date);
    }

    /** 없으면 null */
    public DailyBalance dailyBalance(LocalDate date) {
        return settlementMapper.findDailyBalance(date);
    }

    /** 월 집계 — 명세 16.6 */
    public List<MonthlyRow> monthly(YearMonth month) {
        return settlementMapper.monthlyAggregate(month.atDay(1), month.atEndOfMonth());
    }

    /** 지급 실행: 가짜 이체, 실패율 5% — 명세 16.4 */
    @Transactional
    public Map<String, Object> runPayout(LocalDate date) {
        List<Ledger> due = settlementMapper.findDuePending(date);
        Map<Long, List<Ledger>> byRestaurant = new LinkedHashMap<>();
        due.forEach(l -> byRestaurant.computeIfAbsent(l.restaurantId(), k -> new ArrayList<>()).add(l));

        int done = 0;
        int failed = 0;
        for (Map.Entry<Long, List<Ledger>> e : byRestaurant.entrySet()) {
            long amount = e.getValue().stream().mapToLong(Ledger::netAmount).sum();
            boolean fail = random.nextDouble() < payoutFailRate;
            if (fail) {
                settlementMapper.insertPayout(e.getKey(), date, amount, "FAILED", "가짜 이체 실패 (시뮬레이션)");
                failed++; // 원장은 PENDING 유지 → 다음 지급 실행에서 재처리 (16.4)
            } else {
                Long payoutId = settlementMapper.insertPayout(e.getKey(), date, amount, "DONE", null);
                settlementMapper.markLedgersPaid(e.getValue().stream().map(Ledger::id).toList(), payoutId);
                done++;
            }
        }
        operationLog.audit(null, "PAYOUT_RUN", "PAYOUT", date.toString(),
                "done=" + done + ", failed=" + failed + ", ledgers=" + due.size());
        log.info("payout run date={} done={} failed={}", date, done, failed);
        return Map.of("date", date.toString(), "restaurants", byRestaurant.size(), "done", done, "failed", failed);
    }

    /**
     * 보관 금액 잔액 대사 — 명세 16.5.
     * 2단계 확장: 포인트 사용분은 지급 재원을 우리가 충당하므로 유입(point_in)으로 더한다
     */
    @Transactional
    public DailyBalance runDailyBalance(LocalDate date) {
        LocalDate prevDate = date.minusDays(1);
        DailyBalance prevRow = settlementMapper.findDailyBalance(prevDate);
        long prev = prevRow != null ? prevRow.expectedBalance()
                : paymentRecords.totalApprovedUntil(prevDate) + points.usedUntil(prevDate)
                  - paymentRecords.totalRefundedUntil(prevDate)
                  - settlementMapper.totalPaidOutUntil(prevDate) - settlementMapper.totalFeeOutUntil(prevDate);

        long paidIn = paymentRecords.totalApprovedUntil(date) - paymentRecords.totalApprovedUntil(prevDate);
        long refunded = paymentRecords.totalRefundedUntil(date) - paymentRecords.totalRefundedUntil(prevDate);
        long pointIn = points.usedUntil(date) - points.usedUntil(prevDate);
        long paidOut = settlementMapper.paidOutOn(date);
        long feeOut = settlementMapper.feeOutOn(date);
        long expected = prev + paidIn + pointIn - refunded - paidOut - feeOut;

        long actual = paymentRecords.totalApprovedUntil(date) + points.usedUntil(date)
                - paymentRecords.totalRefundedUntil(date)
                - settlementMapper.totalPaidOutUntil(date) - settlementMapper.totalFeeOutUntil(date);

        boolean matched = expected == actual;
        settlementMapper.upsertDailyBalance(date, prev, paidIn, refunded, pointIn, paidOut, feeOut,
                expected, actual, matched);
        if (!matched) {
            operationLog.review("BALANCE_MISMATCH", "DAILY_BALANCE", 0L,
                    date + " 기대 " + expected + " 실제 " + actual);
        }
        return settlementMapper.findDailyBalance(date);
    }
}
