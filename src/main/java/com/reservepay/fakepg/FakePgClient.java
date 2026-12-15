package com.reservepay.fakepg;

import com.reservepay.common.Kst;
import com.reservepay.payment.PgClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 가짜 PG 어댑터. 실제 포트원 어댑터와 같은 인터페이스로 교체 가능 — 설계서 3.3 */
@Component
public class FakePgClient implements PgClient {

    public static final String CHANNEL = "FAKE_A";

    private final FakePgMapper fakePgMapper;

    public FakePgClient(FakePgMapper fakePgMapper) {
        this.fakePgMapper = fakePgMapper;
    }

    @Override
    public String channel() {
        return CHANNEL;
    }

    @Override
    public PgResult getPayment(String paymentKey) {
        FakePgMapper.FakePgPayment p = fakePgMapper.findByPaymentKey(paymentKey);
        if (p == null) {
            return PgResult.notFound();
        }
        return new PgResult(mapStatus(p.status()), p.pgTxId(), p.amount(), p.canceledAmount(), p.status());
    }

    @Override
    @Transactional
    public PgResult cancel(String paymentKey, long cancelAmount, String reason) {
        FakePgMapper.FakePgPayment before = fakePgMapper.findByPaymentKey(paymentKey);
        if (before == null) {
            return PgResult.notFound();
        }
        int updated = fakePgMapper.cancel(paymentKey, cancelAmount);
        if (updated == 0) {
            return new PgResult(PgStatus.FAILED, before.pgTxId(), before.amount(), before.canceledAmount(),
                    "CANCEL_AMOUNT_EXCEEDED");
        }
        fakePgMapper.insertSettlementRecord(CHANNEL, "CANCEL", before.pgTxId(), paymentKey, cancelAmount, Kst.today());
        FakePgMapper.FakePgPayment after = fakePgMapper.findByPaymentKey(paymentKey);
        return new PgResult(mapStatus(after.status()), after.pgTxId(), after.amount(), after.canceledAmount(), after.status());
    }

    @Override
    @Transactional
    public PgResult chargeBillingKey(String billingKey, String paymentKey, long amount) {
        FakePgMapper.FakeBillingKey key = fakePgMapper.findBillingKey(billingKey);
        if (key == null || !"ISSUED".equals(key.status())) {
            return new PgResult(PgStatus.FAILED, null, null, null, "UNKNOWN_BILLING_KEY");
        }
        if (Boolean.TRUE.equals(key.alwaysDecline())) {
            return new PgResult(PgStatus.FAILED, null, null, null, "CARD_DECLINED"); // 한도·정지 흉내 (5.3)
        }
        String pgTxId = "FAKEA" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        fakePgMapper.approve(CHANNEL, pgTxId, paymentKey, amount);
        // 매입 기준일: 승인 당일로 단순화. shortcut: 실제 PG는 승인 다음 영업일 매입, 실 PG 연동 시 분리
        fakePgMapper.insertSettlementRecord(CHANNEL, "PAYMENT", pgTxId, paymentKey, amount, Kst.today());
        return new PgResult(PgStatus.APPROVED, pgTxId, amount, 0L, "APPROVED");
    }

    private PgStatus mapStatus(String raw) {
        return switch (raw) {
            case "APPROVED" -> PgStatus.APPROVED;
            case "PARTIAL_CANCELED" -> PgStatus.PARTIAL_CANCELED;
            case "CANCELED" -> PgStatus.CANCELED;
            default -> PgStatus.UNKNOWN; // 모르는 상태값은 확인 중 (6.3)
        };
    }
}
