package com.reservepay.order;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Ids;
import com.reservepay.common.Kst;
import com.reservepay.payment.Payment;
import com.reservepay.payment.PaymentMapper;
import com.reservepay.payment.PgRouter;
import com.reservepay.payment.RefundRequest;
import com.reservepay.payment.RefundService;
import com.reservepay.restaurant.RestaurantMapper;
import com.reservepay.restaurant.RestaurantPolicy;
import com.reservepay.restaurant.SeatSlot;
import com.reservepay.settlement.SettlementService;
import com.reservepay.support.SupportMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    private static final Duration HOLD_TTL = Duration.ofMinutes(10);   // 좌석 선점 만료 (17.1)
    private static final int NO_DEPOSIT_MAX_ACTIVE = 3;                // 예약금 없는 예약 동시 보유 (4.6 권장값)

    private final OrderMapper orderMapper;
    private final RestaurantMapper restaurantMapper;
    private final PaymentMapper paymentMapper;
    private final RefundService refundService;
    private final SettlementService settlementService;
    private final SupportMapper supportMapper;
    private final TransactionTemplate transactionTemplate;
    private final com.reservepay.autopay.BillingKeyMapper billingKeyMapper;
    private final com.reservepay.push.PushMapper pushMapper;
    private final PgRouter pgRouter;
    private final int feeRateBps;

    public OrderService(OrderMapper orderMapper, RestaurantMapper restaurantMapper, PaymentMapper paymentMapper,
                        RefundService refundService, SettlementService settlementService, SupportMapper supportMapper,
                        TransactionTemplate transactionTemplate,
                        com.reservepay.autopay.BillingKeyMapper billingKeyMapper,
                        com.reservepay.push.PushMapper pushMapper,
                        PgRouter pgRouter,
                        @Value("${reservepay.fee-rate-bps:300}") int feeRateBps) {
        this.orderMapper = orderMapper;
        this.restaurantMapper = restaurantMapper;
        this.paymentMapper = paymentMapper;
        this.refundService = refundService;
        this.settlementService = settlementService;
        this.supportMapper = supportMapper;
        this.transactionTemplate = transactionTemplate;
        this.billingKeyMapper = billingKeyMapper;
        this.pushMapper = pushMapper;
        this.pgRouter = pgRouter;
        this.feeRateBps = feeRateBps;
    }

    /**
     * 주문 생성 — 설계서 4.2.
     * 멱등성 키 확인 → 좌석 선점 → 주문 생성(결제 대기). 주문서는 결제 전에 만든다.
     */
    @Transactional
    public Map<String, Object> create(Long memberId, Long slotId, int headcount, String idempotencyKey,
                                      String method, boolean autoPay) {
        // 멱등성 키 확인을 선점보다 먼저 (4.2 원칙)
        Order existing = orderMapper.findByIdempotencyKey(memberId, idempotencyKey);
        if (existing != null) {
            return toCreateResponse(existing);
        }
        SeatSlot slot = restaurantMapper.findSlotById(slotId);
        if (slot == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (slot.slotAt().isBefore(Instant.now())) {
            throw new ApiException(ErrorCode.RSV_2003); // 구매 가능 여부 확인
        }
        RestaurantPolicy policy = restaurantMapper.findCurrentPolicy(slot.restaurantId());
        long deposit = (long) (policy == null ? 0 : policy.depositPerPerson()) * headcount;

        if (deposit == 0 && orderMapper.countActiveNoDeposit(memberId) >= NO_DEPOSIT_MAX_ACTIVE) {
            throw new ApiException(ErrorCode.RSV_2005);
        }
        if (autoPay && (billingKeyMapper.findActive(memberId) == null || pushMapper.countByMember(memberId) == 0)) {
            // 자동결제 신청 조건: 카드 등록 + 푸시 구독. 없으면 안내하고 현장 결제로 (5.2)
            throw new ApiException(ErrorCode.RSV_2006);
        }
        // 좌석 선점: 조건부 UPDATE (7장 1단계). 실패하면 트랜잭션 롤백으로 함께 풀림
        if (restaurantMapper.holdSeats(slotId, headcount) == 0) {
            throw new ApiException(ErrorCode.RSV_2001);
        }
        String status = deposit == 0 ? Order.CONFIRMED : Order.PENDING_PAYMENT; // 예약금 없으면 바로 확정 (4.6)
        Instant holdExpiresAt = deposit == 0 ? null : Instant.now().plus(HOLD_TTL);
        Long orderId;
        try {
            orderId = orderMapper.insert(memberId, slot.restaurantId(), slotId, slot.slotAt(), headcount,
                    deposit, feeRateBps, RefundPolicy.DEFAULT_RULE_JSON, status, idempotencyKey, holdExpiresAt,
                    autoPay);
        } catch (DuplicateKeyException e) {
            throw new ApiException(ErrorCode.RSV_2002); // 동시 중복 요청: 롤백으로 선점도 해제
        }
        if (deposit > 0) {
            paymentMapper.insert(Ids.newPaymentKey(), orderId, method, deposit, pgRouter.forNewPayment().channel());
        }
        supportMapper.insertHistory(orderId, null, "ORDER_CREATED", null, status, "MEMBER:" + memberId, null);
        if (deposit == 0) {
            supportMapper.insertNotification(memberId, "예약 확정", "예약금 없는 예약이 확정되었습니다.");
        }
        return toCreateResponse(orderMapper.findById(orderId));
    }

    /** 취소 — 설계서 4.4. 주문 ID로만 받고, 주문에 복사해 둔 환불 규정으로 계산 */
    public Map<String, Object> cancel(Long memberId, Long orderId, String refundKey) {
        Order order = orderMapper.findById(orderId);
        if (order == null || !order.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        long refundAmount = RefundPolicy.refundAmount(order.refundRule(), order.depositAmount(),
                Kst.dateOf(order.slotAt()), Kst.today());
        long penalty = order.depositAmount() - refundAmount;

        doCancelTx(order, refundAmount, penalty);

        RefundRequest refund = null;
        if (order.depositAmount() > 0) {
            Payment payment = approvedPayment(orderId);
            if (payment != null) {
                if (refundAmount > 0) {
                    refund = refundService.requestRefund(orderId, payment.id(), refundAmount, "CANCEL", refundKey);
                }
                if (penalty > 0) {
                    // 늦은 취소 위약금: 남은 금액 − 수수료가 식당 몫 (16.1)
                    settlementService.addPenaltyLedger(order, payment.id(), "LATE_CANCEL_PENALTY", penalty);
                }
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", orderId);
        result.put("refundAmount", refundAmount);
        result.put("penalty", penalty);
        result.put("refundStatus", refund == null ? null : refund.status());
        return result;
    }

    /** 상태 전이와 좌석 반환을 한 트랜잭션으로. PG 호출(환불)은 이 밖에서 한다 (4.2 원칙) */
    private void doCancelTx(Order order, long refundAmount, long penalty) {
        transactionTemplate.executeWithoutResult(tx -> {
            if (orderMapper.transition(order.id(), Order.CONFIRMED, Order.CANCELED) == 0) {
                throw new ApiException(ErrorCode.RSV_2004);
            }
            restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
            supportMapper.insertHistory(order.id(), null, "ORDER_CANCELED", Order.CONFIRMED, Order.CANCELED,
                    "MEMBER:" + order.memberId(), "환불 " + refundAmount + "원, 위약금 " + penalty + "원");
            supportMapper.insertNotification(order.memberId(), "예약 취소",
                    "예약이 취소되었습니다. 환불 예정 금액 " + refundAmount + "원");
        });
    }

    /** 방문·노쇼 확정 — 설계서 4.3. actor: OWNER | SYSTEM */
    public Map<String, Object> confirmVisit(Order order, String actor, Long actorMemberId) {
        if (orderMapper.confirmVisitOrNoShow(order.id(), Order.VISITED, actor) == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        supportMapper.insertHistory(order.id(), null, "VISIT_CONFIRMED", order.status(), Order.VISITED, actor, null);
        supportMapper.insertAudit(actorMemberId, "VISIT_CONFIRM", "ORDER", order.id().toString(), "actor=" + actor);
        RefundRequest refund = null;
        if (order.depositAmount() > 0) {
            Payment payment = approvedPayment(order.id());
            if (payment != null && payment.remainingCancelable() > 0) {
                // 방문 확정 → 즉시 전액 환불, 실패하면 재시도 대기로 (4.3)
                refund = refundService.requestRefund(order.id(), payment.id(), payment.remainingCancelable(),
                        "SYSTEM".equals(actor) ? "AUTO_VISIT" : "VISIT", "visit-" + order.id());
            }
        }
        supportMapper.insertNotification(order.memberId(), "방문 확인",
                order.depositAmount() > 0 ? "방문이 확인되어 예약금 전액 환불이 진행됩니다." : "방문이 확인되었습니다.");
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.id());
        result.put("status", Order.VISITED);
        result.put("refundStatus", refund == null ? null : refund.status());
        return result;
    }

    public Map<String, Object> confirmNoShow(Order order, Long actorMemberId) {
        // 노쇼는 식당이 돈을 가져가는 처리라 사장님만 (4.3). actor는 항상 OWNER
        if (orderMapper.confirmVisitOrNoShow(order.id(), Order.NO_SHOW, "OWNER") == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        supportMapper.insertHistory(order.id(), null, "NOSHOW_CONFIRMED", order.status(), Order.NO_SHOW, "OWNER", null);
        supportMapper.insertAudit(actorMemberId, "NOSHOW_CONFIRM", "ORDER", order.id().toString(), null);
        if (order.depositAmount() > 0) {
            Payment payment = approvedPayment(order.id());
            if (payment != null) {
                // 노쇼 위약금: 예약금 − 수수료 (16.1). 환불 없음
                settlementService.addPenaltyLedger(order, payment.id(), "NOSHOW_PENALTY", order.depositAmount());
            }
        }
        supportMapper.insertNotification(order.memberId(), "노쇼 처리", "방문하지 않아 예약금이 환불되지 않습니다.");
        return Map.of("orderId", order.id(), "status", Order.NO_SHOW);
    }

    /** 예약금 결제만. 같은 주문에 붙은 식사비(MEAL) 결제를 환불·정산하지 않도록 종류로 거른다 */
    Payment approvedPayment(Long orderId) {
        return paymentMapper.findByOrderId(orderId).stream()
                .filter(p -> Payment.KIND_DEPOSIT.equals(p.kind()))
                .filter(p -> Payment.APPROVED.equals(p.status()) || Payment.PARTIAL_CANCELED.equals(p.status()))
                .findFirst().orElse(null);
    }

    private Map<String, Object> toCreateResponse(Order order) {
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.id());
        result.put("status", order.status());
        result.put("depositAmount", order.depositAmount());
        if (Order.PENDING_PAYMENT.equals(order.status())) {
            Payment payment = paymentMapper.findByOrderId(order.id()).stream().findFirst().orElse(null);
            result.put("paymentKey", payment == null ? null : payment.paymentKey());
            result.put("pgChannel", payment == null ? null : payment.pgChannel());
            result.put("holdExpiresAt", order.holdExpiresAt());
        }
        return result;
    }
}
