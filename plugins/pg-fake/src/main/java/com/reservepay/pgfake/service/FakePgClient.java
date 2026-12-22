package com.reservepay.pgfake.service;

import com.reservepay.contracts.SharedErrors;
import com.reservepay.contracts.event.PgTransactionRecorded;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.pgfake.mapper.FakePgMapper;
import com.reservepay.pgfake.model.FakeBillingKey;
import com.reservepay.pgfake.model.FakePgPayment;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;

/**
 * 테스트용 가짜 PG. 토스와 같은 순서(결제창 인증 → 서버 승인)로 동작한다.
 * 채널마다 하나씩 만들어지고({@link FakePgChannels}), 장애를 켜면 모든 호출이 응답 없이 실패한다
 */
public class FakePgClient implements PgClient {

    private final String channel;
    private final FakePgMapper fakePgMapper;
    private final ApplicationEventPublisher events;
    private final FakeFaults faults;

    public FakePgClient(String channel, FakePgMapper fakePgMapper, ApplicationEventPublisher events,
                        FakeFaults faults) {
        this.channel = channel;
        this.fakePgMapper = fakePgMapper;
        this.events = events;
        this.faults = faults;
    }

    @Override
    public String channel() {
        return channel;
    }

    @Override
    public Set<Capability> capabilities() {
        return EnumSet.allOf(Capability.class);
    }

    @Override
    public boolean requiresPgPaymentKey() {
        return false;
    }

    @Override
    @Transactional
    public PgResult confirm(PgRef ref, long amount) {
        faults.check(channel);
        FakePgPayment p = fakePgMapper.findByPaymentKey(ref.paymentKey());
        if (p != null && p.amount() != amount) {
            return PgResult.failed("AMOUNT_MISMATCH");
        }
        if (p != null && fakePgMapper.confirm(ref.paymentKey()) > 0) {
            record("PAYMENT", p.pgTxId(), ref.paymentKey(), amount);
        }
        return getPayment(ref);
    }

    @Override
    public PgResult getPayment(PgRef ref) {
        faults.check(channel);
        FakePgPayment p = fakePgMapper.findByPaymentKey(ref.paymentKey());
        return p == null ? PgResult.notFound() : toResult(p, p.status());
    }

    @Override
    @Transactional
    public PgResult cancel(PgRef ref, long cancelAmount, long remaining, String reason, String idempotencyKey) {
        faults.check(channel);
        FakePgPayment before = fakePgMapper.findByPaymentKey(ref.paymentKey());
        if (before == null) {
            return PgResult.notFound();
        }
        if (before.amount() - before.canceledAmount() != remaining) {
            return PgResult.unknown("NOT_MATCHES_REFUNDABLE_AMOUNT");
        }
        if (fakePgMapper.cancel(ref.paymentKey(), cancelAmount) == 0) {
            return PgResult.failed("CANCEL_AMOUNT_EXCEEDED");
        }
        record("CANCEL", before.pgTxId(), ref.paymentKey(), cancelAmount);
        return getPayment(ref);
    }

    /** 가짜 카드 등록창은 authKey 자리에 빌링키를 그대로 돌려준다 */
    @Override
    public IssuedBillingKey issueBillingKey(String authKey, String customerKey) {
        FakeBillingKey key = fakePgMapper.findBillingKey(authKey);
        if (key == null) {
            throw new ApiException(SharedErrors.PAY_3010);
        }
        return new IssuedBillingKey(key.billingKey(), key.cardLabel());
    }

    @Override
    @Transactional
    public PgResult chargeBillingKey(String billingKey, String customerKey, PgRef ref, long amount, String orderName) {
        faults.check(channel);
        FakeBillingKey key = fakePgMapper.findBillingKey(billingKey);
        if (key == null || !"ISSUED".equals(key.status())) {
            return PgResult.failed("UNKNOWN_BILLING_KEY");
        }
        if (Boolean.TRUE.equals(key.alwaysDecline())) {
            return PgResult.failed("CARD_DECLINED"); // 한도·정지 흉내 (5.3)
        }
        fakePgMapper.authenticate(channel, newTxId(), ref.paymentKey(), amount, 0);
        return confirm(ref, amount);
    }

    /** 가짜 PG의 정산 내역 — 명세 9.4, 16.3. 정산 플러그인이 받아 저장한다 */
    private void record(String type, String pgTxId, String paymentKey, long amount) {
        events.publishEvent(new PgTransactionRecorded(channel,
                new PgTransaction(type, pgTxId, paymentKey, amount), Kst.today()));
    }

    static String newTxId() {
        return "FAKEA" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private PgResult toResult(FakePgPayment p, String raw) {
        PgStatus status = switch (p.status()) {
            case "IN_PROGRESS" -> PgStatus.AUTHENTICATED;
            case "APPROVED" -> PgStatus.APPROVED;
            case "PARTIAL_CANCELED" -> PgStatus.PARTIAL_CANCELED;
            case "CANCELED" -> PgStatus.CANCELED;
            default -> PgStatus.UNKNOWN; // 모르는 상태값은 확인 중 (6.3)
        };
        return new PgResult(status, null, p.pgTxId(), p.amount(), p.canceledAmount(), p.approvedAt(),
                p.installmentMonths(), raw);
    }
}
