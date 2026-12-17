package com.reservepay.payment.service;

import com.reservepay.contracts.CardCharges;
import com.reservepay.contracts.Members;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.PgRef;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.model.Payment;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 자동결제 플러그인에 등록 카드 청구를 제공한다 */
@Component
public class CardChargesAdapter implements CardCharges {

    private final PaymentMapper paymentMapper;
    private final PaymentService paymentService;
    private final RefundService refundService;
    private final PgRouter pgRouter;
    private final Members members;

    public CardChargesAdapter(PaymentMapper paymentMapper, PaymentService paymentService, RefundService refundService,
                              PgRouter pgRouter, Members members) {
        this.paymentMapper = paymentMapper;
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.pgRouter = pgRouter;
        this.members = members;
    }

    @Override
    public IssuedCard issueCard(Long memberId, String authKey) {
        PgClient pg = pgRouter.forNewPayment(Set.of(PgClient.Capability.BILLING));
        PgClient.IssuedBillingKey issued = pg.issueBillingKey(authKey, members.customerKey(memberId));
        return new IssuedCard(pg.channel(), issued.billingKey(), issued.cardLabel());
    }

    @Override
    public Charge start(Long orderId, long amount, String pgChannel) {
        Instant now = Instant.now();
        Long id = paymentMapper.insertMealCharging(Payment.newKey(), orderId, amount, pgChannel,
                now.plus(PaymentService.CONFIRMING_TTL), now.plus(PaymentService.IN_FLIGHT));
        return toCharge(paymentMapper.findById(id));
    }

    @Override
    public PgResult charge(Charge charge, String billingKey, Long memberId, String orderName) {
        return pgRouter.call(charge.pgChannel(), pg -> pg.chargeBillingKey(
                billingKey, members.customerKey(memberId), ref(charge), charge.amount(), orderName));
    }

    @Override
    public PgResult lookup(Charge charge) {
        return pgRouter.call(charge.pgChannel(), pg -> pg.getPayment(ref(charge)));
    }

    @Override
    public List<Charge> findDue() {
        return paymentMapper.findRequeryDue(Payment.KIND_MEAL).stream().map(CardChargesAdapter::toCharge).toList();
    }

    @Override
    public boolean approve(Charge charge, PgResult result) {
        return paymentMapper.markApproved(charge.paymentId(), result.pgPaymentKey(), result.pgTxId(),
                PaymentService.captureDate(result), result.installmentMonths(), PaymentService.rawJson(result)) > 0;
    }

    @Override
    public void fail(Charge charge, PgResult result) {
        paymentMapper.markFailed(charge.paymentId(), PaymentService.rawJson(result));
    }

    @Override
    public void checkLater(Charge charge, String reason, Instant next) {
        paymentMapper.markConfirming(charge.paymentId(), reason, charge.deadline(), next);
    }

    @Override
    public void stopChecking(Charge charge) {
        paymentMapper.stopRequery(charge.paymentId());
    }

    @Override
    public void voidApproval(Charge charge, PgResult approved) {
        paymentService.voidApproval(paymentMapper.findById(charge.paymentId()), approved);
    }

    @Override
    public void refund(Long orderId, Long paymentId, long amount, String reason, String refundKey) {
        refundService.requestRefund(orderId, paymentId, amount, reason, refundKey);
    }

    private static Charge toCharge(Payment p) {
        return new Charge(p.id(), p.paymentKey(), p.pgPaymentKey(), p.pgChannel(), p.amount(), p.confirmDeadline());
    }

    private static PgRef ref(Charge charge) {
        return new PgRef(charge.paymentKey(), charge.pgPaymentKey());
    }
}
