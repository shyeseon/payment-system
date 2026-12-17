package com.reservepay.settlement.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.PaymentRecords;
import com.reservepay.contracts.Points;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.DailyBalance;
import java.time.LocalDate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 보관 금액 잔액 대사 — 명세 16.5.
 * 기대 잔액은 내부 결제·환불 기록, 실제 잔액은 PG 거래 내역으로 계산해 비교한다.
 * 지급은 가짜 이체라 비교할 은행 내역이 없어 양쪽에 내부 기록을 쓴다.
 * 포인트 사용분은 지급 재원을 우리가 충당하므로 유입(point_in)으로 더한다.
 */
@Service
public class BalanceService {

    private final SettlementMapper settlementMapper;
    private final PaymentRecords paymentRecords;
    private final Points points;
    private final ReconService reconService;
    private final OperationLog operationLog;
    private final TransactionTemplate transactionTemplate;

    public BalanceService(SettlementMapper settlementMapper, PaymentRecords paymentRecords,
                          ObjectProvider<Points> points, ReconService reconService, OperationLog operationLog,
                          TransactionTemplate transactionTemplate) {
        this.settlementMapper = settlementMapper;
        this.paymentRecords = paymentRecords;
        this.points = points.getIfAvailable(() -> Points.NONE);
        this.reconService = reconService;
        this.operationLog = operationLog;
        this.transactionTemplate = transactionTemplate;
    }

    /** 없으면 null */
    public DailyBalance find(LocalDate date) {
        return settlementMapper.findDailyBalance(date);
    }

    public DailyBalance run(LocalDate date) {
        reconService.collect(date); // PG 호출은 트랜잭션 밖. 수집에 실패하면 잔액도 계산하지 않는다
        return transactionTemplate.execute(tx -> calculate(date));
    }

    private DailyBalance calculate(LocalDate date) {
        LocalDate prevDate = date.minusDays(1);
        DailyBalance prevRow = settlementMapper.findDailyBalance(prevDate);
        // 전날 기록이 없으면 내부 기록으로 시작 잔액을 잡는다
        long prevExpected = prevRow != null ? prevRow.expectedBalance() : internalBalanceUntil(prevDate);
        long prevActual = prevRow != null ? prevRow.actualBalance() : prevExpected;

        long paidIn = paymentRecords.totalApprovedUntil(date) - paymentRecords.totalApprovedUntil(prevDate);
        long refunded = paymentRecords.totalRefundedUntil(date) - paymentRecords.totalRefundedUntil(prevDate);
        long pointIn = points.usedUntil(date) - points.usedUntil(prevDate);
        long paidOut = settlementMapper.paidOutOn(date);
        long feeOut = settlementMapper.feeOutOn(date);

        long expected = prevExpected + paidIn - refunded + pointIn - paidOut - feeOut;
        long actual = prevActual + settlementMapper.pgNetOn(date) + pointIn - paidOut - feeOut;

        boolean matched = expected == actual;
        settlementMapper.upsertDailyBalance(date, prevExpected, paidIn, refunded, pointIn, paidOut, feeOut,
                expected, actual, matched);
        // 전날부터 이어진 같은 차이는 이미 수동 확인 큐에 있으므로 다시 올리지 않는다
        if (actual - expected != prevActual - prevExpected) {
            operationLog.review("BALANCE_MISMATCH", "DAILY_BALANCE", 0L,
                    date + " 기대 " + expected + " 실제 " + actual);
        }
        return settlementMapper.findDailyBalance(date);
    }

    private long internalBalanceUntil(LocalDate date) {
        return paymentRecords.totalApprovedUntil(date) - paymentRecords.totalRefundedUntil(date)
                + points.usedUntil(date)
                - settlementMapper.totalPaidOutUntil(date) - settlementMapper.totalFeeOutUntil(date);
    }
}
