package com.reservepay.payment.service;

import com.reservepay.contracts.StatusSource;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.Capability;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.mapper.RefundMapper;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 결제 기능의 상태와 지표 — 명세 9.6, 15. 경보 기준은 명세에 없어 출발값으로 둔 것이다 */
@Component
public class PaymentStatus implements StatusSource {

    private static final long CONFIRMING_ALERT = 10;
    private static final long REFUND_WAITING_ALERT = 10;

    private final PgRouter pgRouter;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;

    public PaymentStatus(PgRouter pgRouter, PaymentMapper paymentMapper, RefundMapper refundMapper) {
        this.pgRouter = pgRouter;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
    }

    @Override
    public List<Feature> features() {
        List<PgClient> configured = pgRouter.configured();
        List<PgClient> open = pgRouter.open();
        Set<Capability> all = capabilities(configured);
        Set<Capability> usable = capabilities(open);

        Feature payment;
        if (!usable.contains(Capability.CARD)) {
            payment = new Feature("payment", Level.DOWN, "지금은 결제를 이용할 수 없습니다. 예약 조회는 가능합니다.");
        } else if (!usable.containsAll(without(all, Capability.BILLING))) {
            // 주 채널이 막혀 보조 채널로 받는 중. 보조 채널이 지원하지 않는 수단만 끈다
            Set<Capability> lost = without(all, Capability.BILLING);
            lost.removeAll(usable);
            payment = new Feature("payment", Level.DEGRADED, "일부 결제 수단을 잠시 이용할 수 없습니다: " + lost);
        } else {
            payment = Feature.normal("payment");
        }

        Feature autoPay = !all.contains(Capability.BILLING) || usable.contains(Capability.BILLING)
                ? Feature.normal("autoPay")
                : new Feature("autoPay", Level.DOWN, "자동결제를 이용할 수 없습니다. 현장에서 결제해 주세요.");
        Feature confirm = paymentMapper.countConfirming(true) == 0 ? Feature.normal("paymentConfirm")
                : new Feature("paymentConfirm", Level.DEGRADED, "결제 확인이 늦어지고 있습니다. 다시 결제하지 마세요.");
        Feature refund = refundMapper.countRetryWaiting() == 0 ? Feature.normal("refund")
                : new Feature("refund", Level.DEGRADED, "환불 처리가 늦어지고 있습니다.");
        return List.of(payment, autoPay, confirm, refund);
    }

    @Override
    public List<Metric> metrics() {
        long blocked = pgRouter.configured().size() - pgRouter.open().size();
        return List.of(
                new Metric("payment.confirming", paymentMapper.countConfirming(false), CONFIRMING_ALERT,
                        "`확인 중`인 결제 수"),
                new Metric("refund.waiting", refundMapper.countRetryWaiting(), REFUND_WAITING_ALERT,
                        "끝나지 않은 환불 수"),
                new Metric("pg.channels.blocked", blocked, null, "차단된 PG 채널 수"));
    }

    private static Set<Capability> capabilities(List<PgClient> clients) {
        Set<Capability> set = EnumSet.noneOf(Capability.class);
        clients.forEach(c -> set.addAll(c.capabilities()));
        return set;
    }

    private static Set<Capability> without(Set<Capability> set, Capability excluded) {
        Set<Capability> copy = EnumSet.copyOf(set.isEmpty() ? EnumSet.noneOf(Capability.class) : set);
        copy.remove(excluded);
        return copy;
    }
}
