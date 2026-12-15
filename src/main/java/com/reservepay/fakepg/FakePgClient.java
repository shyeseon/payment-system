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

    private PgStatus mapStatus(String raw) {
        return switch (raw) {
            case "APPROVED" -> PgStatus.APPROVED;
            case "PARTIAL_CANCELED" -> PgStatus.PARTIAL_CANCELED;
            case "CANCELED" -> PgStatus.CANCELED;
            default -> PgStatus.UNKNOWN; // 모르는 상태값은 확인 중 (6.3)
        };
    }
}
