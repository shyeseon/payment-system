package com.reservepay.settlement;

import com.reservepay.payment.PaymentMapper;
import com.reservepay.payment.RefundMapper;
import com.reservepay.support.SupportMapper;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 대사 — 설계서 16.3.
 * 매칭: PG 거래번호 우선, 비어 있으면 결제 ID. 자동 보정 없이 불일치는 수동 확인 큐 + 정산 보류.
 */
@Service
public class ReconService {

    private final SettlementMapper settlementMapper;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final SupportMapper supportMapper;

    public ReconService(SettlementMapper settlementMapper, PaymentMapper paymentMapper,
                        RefundMapper refundMapper, SupportMapper supportMapper) {
        this.settlementMapper = settlementMapper;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.supportMapper = supportMapper;
    }

    @Transactional
    public Map<String, Object> run(LocalDate date) {
        settlementMapper.deleteReconResults(date); // 재실행 가능하게 그날 결과를 다시 만든다
        int mismatches = 0;
        mismatches += reconPayments(date);
        mismatches += reconCancels(date);
        List<SettlementMapper.ReconResult> results = settlementMapper.findReconResults(date);
        return Map.of("date", date.toString(), "total", results.size(), "mismatches", mismatches);
    }

    private int reconPayments(LocalDate date) {
        List<PaymentMapper.InternalSettleRow> internal = paymentMapper.findApprovedOn(date);
        List<SettlementMapper.PgRecord> pgRecords = settlementMapper.findPgRecords(date, "PAYMENT");

        Map<String, SettlementMapper.PgRecord> byTxId = new HashMap<>();
        Map<String, SettlementMapper.PgRecord> byKey = new HashMap<>();
        Set<Long> duplicatePgIds = new HashSet<>();
        for (SettlementMapper.PgRecord r : pgRecords) {
            if (byTxId.putIfAbsent(r.pgTxId(), r) != null) {
                duplicatePgIds.add(r.id()); // 중복 (16.2 #9)
            }
            if (r.paymentKey() != null) {
                byKey.putIfAbsent(r.paymentKey(), r);
            }
        }

        int mismatches = 0;
        Set<Long> matchedPgIds = new HashSet<>();
        for (PaymentMapper.InternalSettleRow row : internal) {
            SettlementMapper.PgRecord pg = row.pgTxId() != null ? byTxId.get(row.pgTxId()) : null;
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
        for (SettlementMapper.PgRecord r : pgRecords) {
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

    /** 방문 건마다 전액 취소가 나가므로 취소 누락이 핵심 — 설계서 16.3 */
    private int reconCancels(LocalDate date) {
        List<RefundMapper.CancelSettleRow> internal = refundMapper.findRefundsDoneOn(date);
        List<SettlementMapper.PgRecord> pgRecords = settlementMapper.findPgRecords(date, "CANCEL");

        // 같은 결제에 부분취소가 여러 번일 수 있어 (거래번호, 금액) 묶음으로 맞춘다
        Map<String, Integer> pgCount = new HashMap<>();
        for (SettlementMapper.PgRecord r : pgRecords) {
            pgCount.merge(r.pgTxId() + ":" + r.amount(), 1, Integer::sum);
        }
        int mismatches = 0;
        for (RefundMapper.CancelSettleRow row : internal) {
            String key = row.pgTxId() + ":" + row.amount();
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
        for (SettlementMapper.PgRecord r : pgRecords) {
            Integer remain = pgCount.get(r.pgTxId() + ":" + r.amount());
            if (remain != null && remain > 0) {
                pgCount.put(r.pgTxId() + ":" + r.amount(), remain - 1);
                record(date, "CANCEL", r.paymentKey(), r.pgTxId(), "ONLY_PG", "내부 환불 내역 없음", null);
                mismatches++;
            }
        }
        return mismatches;
    }

    private void record(LocalDate date, String type, String paymentKey, String pgTxId, String status,
                        String detail, Long paymentIdForHold) {
        Long id = settlementMapper.insertReconResult(date, type, paymentKey, pgTxId, status, detail);
        supportMapper.insertManualReview("RECON", "RECON_RESULT", id, date + " " + status + " " + detail);
        if (paymentIdForHold != null) {
            settlementMapper.holdByPayment(paymentIdForHold); // 해당 건 정산 보류 (16.2 #9)
        }
    }
}
