package com.reservepay.payment.service;

import com.reservepay.contracts.Deposits;
import com.reservepay.contracts.pg.PgClient.Capability;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.mapper.RefundMapper;
import com.reservepay.payment.model.Payment;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/** 예약 플러그인에 예약금 결제를 제공한다 */
@Component
public class DepositsAdapter implements Deposits {

    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final RefundService refundService;
    private final PgRouter pgRouter;

    public DepositsAdapter(PaymentMapper paymentMapper, RefundMapper refundMapper, RefundService refundService,
                           PgRouter pgRouter) {
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.refundService = refundService;
        this.pgRouter = pgRouter;
    }

    @Override
    public Deposit create(Long orderId, String method, long amount) {
        // 늦은 취소는 일부만 환불하므로 부분취소가 되는 채널이어야 한다
        Set<Capability> required = EnumSet.of(Capability.valueOf(method), Capability.PARTIAL_CANCEL);
        String channel = pgRouter.forNewPayment(required).channel();
        String paymentKey = Payment.newKey();
        Long id = paymentMapper.insert(paymentKey, orderId, method, amount, channel);
        return new Deposit(id, paymentKey, channel, amount);
    }

    @Override
    public Deposit find(Long orderId) {
        return deposits(orderId).findFirst().map(DepositsAdapter::toDeposit).orElse(null);
    }

    @Override
    public Deposit findApproved(Long orderId) {
        return deposits(orderId)
                .filter(p -> Payment.APPROVED.equals(p.status()) || Payment.PARTIAL_CANCELED.equals(p.status()))
                .findFirst().map(DepositsAdapter::toDeposit).orElse(null);
    }

    @Override
    public boolean expire(Long orderId) {
        return deposits(orderId).allMatch(p -> !Payment.CONFIRMING.equals(p.status())
                && (!Payment.PENDING.equals(p.status()) || paymentMapper.expirePending(p.id()) > 0));
    }

    @Override
    public String refund(Long orderId, Long paymentId, long amount, String reason, String refundKey) {
        return refundService.requestRefund(orderId, paymentId, amount, reason, refundKey).status();
    }

    @Override
    public List<PaymentView> payments(Long orderId) {
        return paymentMapper.findByOrderId(orderId).stream().map(p -> new PaymentView(
                p.paymentKey(), p.amount(), p.status(), p.method(), p.remainingCancelable())).toList();
    }

    @Override
    public List<RefundView> refunds(Long orderId) {
        return refundMapper.findByOrder(orderId).stream()
                .map(r -> new RefundView(r.amount(), r.reason(), r.status())).toList();
    }

    /** 예약금 결제만. 같은 주문에 붙은 식사비(MEAL) 결제를 환불·정산하지 않도록 종류로 거른다 */
    private Stream<Payment> deposits(Long orderId) {
        return paymentMapper.findByOrderId(orderId).stream().filter(p -> Payment.KIND_DEPOSIT.equals(p.kind()));
    }

    private static Deposit toDeposit(Payment p) {
        return new Deposit(p.id(), p.paymentKey(), p.pgChannel(), p.remainingCancelable());
    }
}
