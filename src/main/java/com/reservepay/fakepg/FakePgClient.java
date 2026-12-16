package com.reservepay.fakepg;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Kst;
import com.reservepay.payment.PgClient;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 테스트용 가짜 PG. 토스와 같은 순서(결제창 인증 → 서버 승인)로 동작하고, 채널 목록에 FAKE_A가 있을 때만 켜진다 */
@Component
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_A')")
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
    public boolean requiresPgPaymentKey() {
        return false;
    }

    @Override
    @Transactional
    public PgResult confirm(PgRef ref, long amount) {
        FakePgMapper.FakePgPayment p = fakePgMapper.findByPaymentKey(ref.paymentKey());
        if (p != null && p.amount() != amount) {
            return PgResult.failed("AMOUNT_MISMATCH");
        }
        if (p != null && fakePgMapper.confirm(ref.paymentKey()) > 0) {
            fakePgMapper.insertSettlementRecord(CHANNEL, "PAYMENT", p.pgTxId(), ref.paymentKey(), amount, Kst.today());
        }
        return getPayment(ref);
    }

    @Override
    public PgResult getPayment(PgRef ref) {
        FakePgMapper.FakePgPayment p = fakePgMapper.findByPaymentKey(ref.paymentKey());
        return p == null ? PgResult.notFound() : toResult(p, p.status());
    }

    @Override
    @Transactional
    public PgResult cancel(PgRef ref, long cancelAmount, long remaining, String reason, String idempotencyKey) {
        FakePgMapper.FakePgPayment before = fakePgMapper.findByPaymentKey(ref.paymentKey());
        if (before == null) {
            return PgResult.notFound();
        }
        if (before.amount() - before.canceledAmount() != remaining) {
            return PgResult.unknown("NOT_MATCHES_REFUNDABLE_AMOUNT");
        }
        if (fakePgMapper.cancel(ref.paymentKey(), cancelAmount) == 0) {
            return PgResult.failed("CANCEL_AMOUNT_EXCEEDED");
        }
        fakePgMapper.insertSettlementRecord(CHANNEL, "CANCEL", before.pgTxId(), ref.paymentKey(), cancelAmount, Kst.today());
        return getPayment(ref);
    }

    /** 가짜 카드 등록창은 authKey 자리에 빌링키를 그대로 돌려준다 */
    @Override
    public IssuedBillingKey issueBillingKey(String authKey, String customerKey) {
        FakePgMapper.FakeBillingKey key = fakePgMapper.findBillingKey(authKey);
        if (key == null) {
            throw new ApiException(ErrorCode.PAY_3010);
        }
        return new IssuedBillingKey(key.billingKey(), key.cardLabel());
    }

    @Override
    @Transactional
    public PgResult chargeBillingKey(String billingKey, String customerKey, PgRef ref, long amount, String orderName) {
        FakePgMapper.FakeBillingKey key = fakePgMapper.findBillingKey(billingKey);
        if (key == null || !"ISSUED".equals(key.status())) {
            return PgResult.failed("UNKNOWN_BILLING_KEY");
        }
        if (Boolean.TRUE.equals(key.alwaysDecline())) {
            return PgResult.failed("CARD_DECLINED"); // 한도·정지 흉내 (5.3)
        }
        fakePgMapper.authenticate(CHANNEL, newTxId(), ref.paymentKey(), amount);
        return confirm(ref, amount);
    }

    static String newTxId() {
        return "FAKEA" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private PgResult toResult(FakePgMapper.FakePgPayment p, String raw) {
        PgStatus status = switch (p.status()) {
            case "IN_PROGRESS" -> PgStatus.AUTHENTICATED;
            case "APPROVED" -> PgStatus.APPROVED;
            case "PARTIAL_CANCELED" -> PgStatus.PARTIAL_CANCELED;
            case "CANCELED" -> PgStatus.CANCELED;
            default -> PgStatus.UNKNOWN; // 모르는 상태값은 확인 중 (6.3)
        };
        return new PgResult(status, null, p.pgTxId(), p.amount(), p.canceledAmount(), p.approvedAt(), raw);
    }
}
