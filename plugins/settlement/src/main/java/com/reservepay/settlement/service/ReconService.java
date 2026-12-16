package com.reservepay.settlement.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.PaymentRecords;
import com.reservepay.contracts.event.PgTransactionRecorded;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.PgTransaction;
import com.reservepay.settlement.mapper.SettlementMapper;
import com.reservepay.settlement.model.PgRecord;
import com.reservepay.settlement.model.ReconResult;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대사 — 명세 16.3.
 * 매칭: PG 거래번호 우선, 비어 있으면 결제 ID. 자동 보정 없이 불일치는 수동 확인 큐 + 정산 보류.
 */
@Service
public class ReconService {

    private final SettlementMapper settlementMapper;
    private final PaymentRecords paymentRecords;
    private final OperationLog operationLog;
    private final List<PgClient> pgClients;
    private final TransactionTemplate transactionTemplate;

    public ReconService(SettlementMapper settlementMapper, PaymentRecords paymentRecords,
                        OperationLog operationLog, List<PgClient> pgClients,
                        TransactionTemplate transactionTemplate) {
        this.settlementMapper = settlementMapper;
        this.paymentRecords = paymentRecords;
        this.operationLog = operationLog;
        this.pgClients = pgClients;
        this.transactionTemplate = transactionTemplate;
    }

    /** 거래 조회 API가 없는 PG가 알려 준 거래 */
    @EventListener
    public void recordPgTransaction(PgTransactionRecorded event) {
        PgTransaction t = event.transaction();
        settlementMapper.insertPgRecord(event.channel(), t.type(), t.pgTxId(), t.paymentKey(), t.amount(), event.date());
    }

    /** PG 거래 내역을 먼저 수집한다. 한 채널이라도 수집에 실패하면 대사하지 않는다(정상 건이 불일치로 보류되는 것을 막음) */
    public Map<String, Object> run(LocalDate date) {
        collect(date);
        return transactionTemplate.execute(tx -> reconcile(date));
    }

    /** PG 거래 내역을 새로 받아 그날 내역을 바꿔 넣는다. 트랜잭션 밖에서 부른다 */
    void collect(LocalDate date) {
        Map<String, List<PgTransaction>> collected = new HashMap<>();
        for (PgClient pg : pgClients) {
            pg.transactions(date).ifPresent(list -> collected.put(pg.channel(), list));
        }
        transactionTemplate.executeWithoutResult(tx -> collected.forEach((channel, list) -> {
            settlementMapper.deletePgRecords(channel, date);
            list.forEach(t -> settlementMapper.insertPgRecord(channel, t.type(), t.pgTxId(),
                    t.paymentKey().length() <= 32 ? t.paymentKey() : null, t.amount(), date));
        }));
    }

    public List<ReconResult> results(LocalDate date) {
        return settlementMapper.findReconResults(date);
    }

    /** 대사 데모: 불일치 주입 — 명세 16.3 (목 데이터에 불일치를 심음) */
    public Map<String, Object> injectDiscrepancies(LocalDate date) {
        int mismatch = settlementMapper.injectAmountMismatch(date);
        int cancelMissing = settlementMapper.injectCancelMissing(date);
        Long bogus = settlementMapper.injectOnlyPg(date);
        return Map.of("date", date.toString(), "amountMismatch", mismatch, "cancelMissing", cancelMissing,
                "onlyPgInserted", bogus != null);
    }

    private Map<String, Object> reconcile(LocalDate date) {
        settlementMapper.deleteReconResults(date); // 재실행 가능하게 그날 결과를 다시 만든다
        int mismatches = 0;
        mismatches += reconPayments(date);
        mismatches += reconCancels(date);
        List<ReconResult> results = settlementMapper.findReconResults(date);
        return Map.of("date", date.toString(), "total", results.size(), "mismatches", mismatches);
    }

    private int reconPayments(LocalDate date) {
        List<PaymentRecords.Entry> internal = paymentRecords.approvedOn(date);
        List<PgRecord> pgRecords = settlementMapper.findPgRecords(date, "PAYMENT");

        Map<String, PgRecord> byTxId = new HashMap<>();
        Map<String, PgRecord> byKey = new HashMap<>();
        Set<Long> duplicatePgIds = new HashSet<>();
        for (PgRecord r : pgRecords) {
            if (byTxId.putIfAbsent(r.pgTxId(), r) != null) {
                duplicatePgIds.add(r.id()); // 중복 (16.2 #9)
            }
            if (r.paymentKey() != null) {
                byKey.putIfAbsent(r.paymentKey(), r);
            }
        }

        int mismatches = 0;
        Set<Long> matchedPgIds = new HashSet<>();
        for (PaymentRecords.Entry row : internal) {
            PgRecord pg = row.pgTxId() != null ? byTxId.get(row.pgTxId()) : null;
            if (pg == null) {
                pg = byKey.get(row.paymentKey()); // 거래번호가 비면 결제 ID로 (16.3)
            }
            if (pg == null) {
                record(date, "PAYMENT", row.paymentKey(), row.pgTxId(), "ONLY_INTERNAL", "PG 내역 없음", row.paymentId());
                mismatches++;
            } else {
                matchedPgIds.add(pg.id());
                if (!pg.amount().equals(row.amount())) {
                    record(date, "PAYMENT", row.paymentKey(), row.pgTxId(), "AMOUNT_MISMATCH",
                            "내부 " + row.amount() + " / PG " + pg.amount(), row.paymentId());
                    mismatches++;
                } else {
                    settlementMapper.insertReconResult(date, "PAYMENT", row.paymentKey(), row.pgTxId(), "MATCHED", null);
                }
            }
        }
        for (PgRecord r : pgRecords) {
            if (duplicatePgIds.contains(r.id())) {
                record(date, "PAYMENT", r.paymentKey(), r.pgTxId(), "DUPLICATE", "PG 중복 내역", null);
                mismatches++;
            } else if (!matchedPgIds.contains(r.id())) {
                record(date, "PAYMENT", r.paymentKey(), r.pgTxId(), "ONLY_PG", "내부 내역 없음", null);
                mismatches++;
            }
        }
        return mismatches;
    }

    /** 방문 건마다 전액 취소가 나가므로 취소 누락이 핵심 — 명세 16.3 */
    private int reconCancels(LocalDate date) {
        List<PaymentRecords.Entry> internal = paymentRecords.refundedOn(date);
        List<PgRecord> pgRecords = settlementMapper.findPgRecords(date, "CANCEL");

        // 같은 결제에 부분취소가 여러 번일 수 있어 (결제 ID, 금액) 묶음으로 맞춘다.
        // 토스는 취소마다 거래번호가 새로 생기므로 거래번호 대신 결제 ID를 쓴다
        Map<String, Integer> pgCount = new HashMap<>();
        for (PgRecord r : pgRecords) {
            pgCount.merge(r.paymentKey() + ":" + r.amount(), 1, Integer::sum);
        }
        int mismatches = 0;
        for (PaymentRecords.Entry row : internal) {
            String key = row.paymentKey() + ":" + row.amount();
            Integer remain = pgCount.get(key);
            if (remain == null || remain == 0) {
                record(date, "CANCEL", row.paymentKey(), row.pgTxId(), "CANCEL_MISSING",
                        "내부 환불 " + row.amount() + "의 PG 취소 내역 없음", row.paymentId());
                mismatches++;
            } else {
                pgCount.put(key, remain - 1);
                settlementMapper.insertReconResult(date, "CANCEL", row.paymentKey(), row.pgTxId(), "MATCHED", null);
            }
        }
        for (PgRecord r : pgRecords) {
            Integer remain = pgCount.get(r.paymentKey() + ":" + r.amount());
            if (remain != null && remain > 0) {
                pgCount.put(r.paymentKey() + ":" + r.amount(), remain - 1);
                record(date, "CANCEL", r.paymentKey(), r.pgTxId(), "ONLY_PG", "내부 환불 내역 없음", null);
                mismatches++;
            }
        }
        return mismatches;
    }

    private void record(LocalDate date, String type, String paymentKey, String pgTxId, String status,
                        String detail, Long paymentIdForHold) {
        Long id = settlementMapper.insertReconResult(date, type, paymentKey, pgTxId, status, detail);
        operationLog.review("RECON", "RECON_RESULT", id, date + " " + status + " " + detail);
        if (paymentIdForHold != null) {
            settlementMapper.holdByPayment(paymentIdForHold); // 해당 건 정산 보류 (16.2 #9)
        }
    }
}
