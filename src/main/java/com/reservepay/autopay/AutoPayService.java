package com.reservepay.autopay;

import com.reservepay.autopay.AutoPayMapper.AutoPayRequest;
import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Ids;
import com.reservepay.common.Kst;
import com.reservepay.member.PayAuthService;
import com.reservepay.order.Order;
import com.reservepay.order.OrderMapper;
import com.reservepay.order.RefundPolicy;
import com.reservepay.payment.PaymentMapper;
import com.reservepay.payment.PgClient;
import com.reservepay.payment.RefundService;
import com.reservepay.point.PointService;
import com.reservepay.restaurant.Restaurant;
import com.reservepay.restaurant.RestaurantMapper;
import com.reservepay.settlement.SettlementMapper;
import com.reservepay.settlement.SettlementService;
import com.reservepay.support.SupportMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 매장 자동결제 — 설계서 5장.
 * 사장님이 금액 입력 → 승인 대기(5분) → 고객이 결제 인증 → 포인트 예약 → 카드 청구 → 성공 시 포인트 확정.
 * PG 호출은 DB 트랜잭션 밖에서, 혼합 결제 실패는 보상(포인트 예약 해제)으로 처리 (5.4).
 */
@Service
public class AutoPayService {

    private static final Logger log = LoggerFactory.getLogger(AutoPayService.class);
    private static final Duration APPROVE_TTL = Duration.ofMinutes(5); // 승인 만료 (5.1)
    private static final int POINT_EARN_BPS = 100; // 적립: 자동결제 금액의 1% — 미정(20.1), 권장값

    private final AutoPayMapper autoPayMapper;
    private final BillingKeyMapper billingKeyMapper;
    private final OrderMapper orderMapper;
    private final RestaurantMapper restaurantMapper;
    private final PaymentMapper paymentMapper;
    private final PointService pointService;
    private final PayAuthService payAuthService;
    private final RefundService refundService;
    private final SettlementService settlementService;
    private final SettlementMapper settlementMapper;
    private final SupportMapper supportMapper;
    private final TextEncryptor textEncryptor;
    private final PgClient pgClient;
    private final TransactionTemplate transactionTemplate;

    public AutoPayService(AutoPayMapper autoPayMapper, BillingKeyMapper billingKeyMapper, OrderMapper orderMapper,
                          RestaurantMapper restaurantMapper, PaymentMapper paymentMapper, PointService pointService,
                          PayAuthService payAuthService, RefundService refundService,
                          SettlementService settlementService, SettlementMapper settlementMapper,
                          SupportMapper supportMapper, TextEncryptor textEncryptor, PgClient pgClient,
                          TransactionTemplate transactionTemplate) {
        this.autoPayMapper = autoPayMapper;
        this.billingKeyMapper = billingKeyMapper;
        this.orderMapper = orderMapper;
        this.restaurantMapper = restaurantMapper;
        this.paymentMapper = paymentMapper;
        this.pointService = pointService;
        this.payAuthService = payAuthService;
        this.refundService = refundService;
        this.settlementService = settlementService;
        this.settlementMapper = settlementMapper;
        this.supportMapper = supportMapper;
        this.textEncryptor = textEncryptor;
        this.pgClient = pgClient;
        this.transactionTemplate = transactionTemplate;
    }

    /** 사장님이 금액 입력 → 승인 대기 생성 + 고객 푸시 — 설계서 5.3의 1~2단계 */
    public Map<String, Object> create(Long ownerMemberId, Long orderId, long amount) {
        Restaurant restaurant = restaurantMapper.findByOwner(ownerMemberId);
        Order order = orderMapper.findById(orderId);
        if (restaurant == null || order == null || !order.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (!Boolean.TRUE.equals(order.autoPay())
                || !(Order.CONFIRMED.equals(order.status()) || Order.AWAITING_CONFIRM.equals(order.status()))) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        BillingKeyMapper.BillingKey key = billingKeyMapper.findActive(order.memberId());
        if (key == null) {
            throw new ApiException(ErrorCode.RSV_2006); // 실패 카드 교체 전까지 자동결제 막음 (5.3)
        }
        Long id;
        try {
            id = autoPayMapper.insert(orderId, restaurant.id(), order.memberId(), amount, key.id(),
                    Instant.now().plus(APPROVE_TTL));
        } catch (DuplicateKeyException e) {
            throw new ApiException(ErrorCode.RSV_2002); // 이미 승인 대기 중인 요청이 있음
        }
        // 푸시에는 식당 이름, 금액, 승인 화면 링크만 (5.3)
        supportMapper.insertNotificationWithLink(order.memberId(), "결제 요청",
                restaurant.name() + " " + amount + "원", "/#autopay-" + id);
        supportMapper.insertHistory(orderId, null, "AUTOPAY_REQUESTED", null, AutoPayRequest.PENDING_APPROVAL,
                "OWNER:" + ownerMemberId, amount + "원");
        return Map.of("requestId", id, "status", AutoPayRequest.PENDING_APPROVAL,
                "expiresAt", Instant.now().plus(APPROVE_TTL).toString());
    }

    /** 고객 승인 — 설계서 5.3의 3~5단계. 인증 토큰은 요청 ID와 금액에 묶여 있다 */
    public Map<String, Object> approve(Long memberId, Long requestId, long pointAmount, String confirmationToken) {
        AutoPayRequest req = autoPayMapper.findById(requestId);
        if (req == null || !req.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (pointAmount < 0 || pointAmount > req.amount()) {
            throw new ApiException(ErrorCode.COM_0001);
        }
        if (req.expiresAt().isBefore(Instant.now())) {
            expire(req); // 배치보다 먼저 들어온 만료 요청
            throw new ApiException(ErrorCode.RSV_2004);
        }
        // 중복 승인 방지: 먼저 청구 중으로 전이 (조건부 UPDATE)
        if (autoPayMapper.transition(requestId, AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.CHARGING) == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        try {
            payAuthService.consume(memberId, "AUTO_PAY", requestId, req.amount(), confirmationToken);
            pointService.reserve(memberId, pointAmount); // 포인트 예약 → 카드 청구 → 성공 시 확정 (5.4)
        } catch (ApiException e) {
            autoPayMapper.transition(requestId, AutoPayRequest.CHARGING, AutoPayRequest.PENDING_APPROVAL);
            throw e;
        }
        long cardAmount = req.amount() - pointAmount;
        Long paymentId = null;
        String pgTxId = null;
        if (cardAmount > 0) {
            BillingKeyMapper.BillingKey key = billingKeyMapper.findActive(memberId);
            if (key == null) {
                failCharge(req, pointAmount, null, "NO_ACTIVE_CARD");
                throw new ApiException(ErrorCode.RSV_2006);
            }
            String paymentKey = Ids.newPaymentKey();
            PgClient.PgResult result;
            try {
                // PG 호출은 트랜잭션 밖 (4.2 원칙)
                result = pgClient.chargeBillingKey(textEncryptor.decrypt(key.billingKeyEnc()), paymentKey, cardAmount);
            } catch (Exception e) {
                // shortcut: 응답 없음의 `확인 중` 재조회 생략(가짜 PG는 동기 확정) — 실 PG 연동 시 결제 재조회 경로 재사용
                log.error("billing charge error requestId={}", requestId, e);
                failCharge(req, pointAmount, null, "PG_ERROR");
                supportMapper.insertManualReview("AUTOPAY_UNRESOLVED", "AUTO_PAY", requestId,
                        "청구 응답 없음: PG 승인 여부 확인 필요");
                throw new ApiException(ErrorCode.PAY_2999);
            }
            if (result.status() != PgClient.PgStatus.APPROVED) {
                failCharge(req, pointAmount, key, result.raw()); // 카드 거절: 자동 재청구하지 않음 (5.3)
                throw new ApiException(ErrorCode.PAY_3008);
            }
            pgTxId = result.pgTxId();
            final String txId = pgTxId;
            paymentId = transactionTemplate.execute(tx -> {
                Long pid = paymentMapper.insertApprovedMeal(paymentKey, req.orderId(), cardAmount,
                        pgClient.channel(), txId, Kst.today());
                pointService.confirmUse(memberId, pointAmount, requestId);
                autoPayMapper.markPaid(requestId, pointAmount, cardAmount, pid);
                return pid;
            });
        } else {
            transactionTemplate.executeWithoutResult(tx -> {
                pointService.confirmUse(memberId, pointAmount, requestId);
                autoPayMapper.markPaid(requestId, pointAmount, 0, null);
            });
        }
        Order order = orderMapper.findById(req.orderId());
        settlementService.addAutoPaymentLedger(order, paymentId, req.amount());
        pointService.earn(memberId, RefundPolicy.fee(req.amount(), POINT_EARN_BPS), requestId);
        supportMapper.insertHistory(req.orderId(), paymentId, "AUTOPAY_PAID", AutoPayRequest.CHARGING,
                AutoPayRequest.PAID, "MEMBER:" + memberId, "포인트 " + pointAmount + "원 + 카드 " + cardAmount + "원");
        supportMapper.insertNotification(memberId, "결제 완료", req.amount() + "원 결제가 완료되었습니다.");
        notifyOwner(req, "자동결제 완료", req.amount() + "원 결제가 완료되었습니다. (주문 " + req.orderId() + ")");
        Map<String, Object> result = new HashMap<>();
        result.put("requestId", requestId);
        result.put("status", AutoPayRequest.PAID);
        result.put("pointAmount", pointAmount);
        result.put("cardAmount", cardAmount);
        result.put("pgTxId", pgTxId);
        return result;
    }

    /** 고객 거절: 요청 취소, 사장님은 금액을 고쳐 다시 요청 — 설계서 5.3 */
    public Map<String, Object> decline(Long memberId, Long requestId) {
        AutoPayRequest req = autoPayMapper.findById(requestId);
        if (req == null || !req.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (autoPayMapper.transition(requestId, AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.DECLINED) == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        supportMapper.insertHistory(req.orderId(), null, "AUTOPAY_DECLINED", AutoPayRequest.PENDING_APPROVAL,
                AutoPayRequest.DECLINED, "MEMBER:" + memberId, null);
        notifyOwner(req, "결제 거절", "고객이 " + req.amount() + "원 결제 요청을 거절했습니다. 금액 확인 후 다시 요청하거나 현장 결제로 진행하세요.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.DECLINED);
    }

    /** 사장님 취소: 금액을 잘못 입력. 승인 전이라 결제 취소가 필요 없다 — 설계서 5.3 */
    public Map<String, Object> cancel(Long ownerMemberId, Long requestId) {
        AutoPayRequest req = requireOwned(ownerMemberId, requestId);
        if (autoPayMapper.transition(requestId, AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.CANCELED) == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        supportMapper.insertHistory(req.orderId(), null, "AUTOPAY_CANCELED", AutoPayRequest.PENDING_APPROVAL,
                AutoPayRequest.CANCELED, "OWNER:" + ownerMemberId, null);
        supportMapper.insertNotification(req.memberId(), "결제 요청 취소", "매장에서 결제 요청을 취소했습니다.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.CANCELED);
    }

    /** 자동결제 환불: 전액만, 카드 취소와 포인트 복구를 한 번의 요청으로 — 설계서 5.4 */
    public Map<String, Object> refund(Long ownerMemberId, Long requestId) {
        AutoPayRequest req = requireOwned(ownerMemberId, requestId);
        if (autoPayMapper.transition(requestId, AutoPayRequest.PAID, AutoPayRequest.REFUNDED) == 0) {
            throw new ApiException(ErrorCode.RSV_2004);
        }
        if (req.cardAmount() > 0 && req.paymentId() != null) {
            refundService.requestRefund(req.orderId(), req.paymentId(), req.cardAmount(),
                    "AUTO_PAY", "autopay-refund-" + requestId);
        }
        pointService.restore(req.memberId(), req.pointAmount(), requestId);
        boolean earnReverted = pointService.revertEarn(req.memberId(),
                RefundPolicy.fee(req.amount(), POINT_EARN_BPS), requestId);
        if (settlementMapper.deletePendingByOrderAndType(req.orderId(), "AUTO_PAYMENT") == 0) {
            // 이미 지급·보류된 원장은 자동 보정하지 않는다 (16.3 원칙)
            supportMapper.insertManualReview("SETTLE_ADJUST", "ORDER", req.orderId(),
                    "자동결제 환불: 지급·보류된 원장 " + req.amount() + "원 수동 조정 필요");
        }
        supportMapper.insertHistory(req.orderId(), req.paymentId(), "AUTOPAY_REFUNDED", AutoPayRequest.PAID,
                AutoPayRequest.REFUNDED, "OWNER:" + ownerMemberId,
                "카드 " + req.cardAmount() + "원 + 포인트 " + req.pointAmount() + "원"
                        + (earnReverted ? "" : ", 적립 회수 불가(이미 사용)"));
        supportMapper.insertNotification(req.memberId(), "결제 환불",
                req.amount() + "원이 환불됩니다. 포인트는 즉시 복구되었습니다.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.REFUNDED);
    }

    /** 승인 만료 — 설계서 5.3: 5분 안에 응답 없음 → 만료, 현장 결제 안내 */
    @Scheduled(fixedDelay = 15_000)
    public void expireDue() {
        autoPayMapper.expireDue().forEach(req -> {
            supportMapper.insertHistory(req.orderId(), null, "AUTOPAY_EXPIRED", AutoPayRequest.PENDING_APPROVAL,
                    AutoPayRequest.EXPIRED, "SYSTEM", null);
            supportMapper.insertNotification(req.memberId(), "결제 요청 만료",
                    "승인 시간이 지나 요청이 만료되었습니다. 현장 결제를 이용해 주세요.");
            notifyOwner(req, "결제 요청 만료", "고객 응답이 없어 요청이 만료되었습니다. 현장 결제로 진행하세요.");
        });
        // shortcut: 청구 중(CHARGING)에 서버가 중단된 건은 자동 복구 없이 수동 큐 — 단계별 로그 기반 재개(5.4 [안])는 미구현
        autoPayMapper.findStuckCharging().forEach(req -> {
            if (autoPayMapper.markFailed(req.id(), "CHARGING_STUCK") > 0) {
                pointService.release(req.memberId(), req.pointAmount());
                supportMapper.insertManualReview("AUTOPAY_UNRESOLVED", "AUTO_PAY", req.id(),
                        "청구 중 중단: PG 승인 여부 확인 후 수동 처리 필요");
            }
        });
    }

    private void expire(AutoPayRequest req) {
        if (autoPayMapper.transition(req.id(), AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.EXPIRED) > 0) {
            supportMapper.insertNotification(req.memberId(), "결제 요청 만료",
                    "승인 시간이 지나 요청이 만료되었습니다. 현장 결제를 이용해 주세요.");
        }
    }

    /** 카드 청구 실패 보상: 포인트 예약 해제, 실패 카드 표시, 현장 결제 안내 — 설계서 5.3, 5.4 */
    private void failCharge(AutoPayRequest req, long pointAmount, BillingKeyMapper.BillingKey key, String reason) {
        pointService.release(req.memberId(), pointAmount);
        autoPayMapper.markFailed(req.id(), reason);
        if (key != null) {
            billingKeyMapper.block(key.id(), reason);
        }
        supportMapper.insertHistory(req.orderId(), null, "AUTOPAY_FAILED", AutoPayRequest.CHARGING,
                AutoPayRequest.FAILED, "SYSTEM", reason);
        supportMapper.insertNotification(req.memberId(), "결제 실패",
                "카드 결제가 거절되었습니다. 현장 결제를 이용하고, 카드를 변경하기 전까지 자동결제를 쓸 수 없습니다.");
        notifyOwner(req, "자동결제 실패", "카드 거절로 결제가 실패했습니다. 현장 결제로 진행하세요.");
    }

    private void notifyOwner(AutoPayRequest req, String title, String body) {
        Restaurant restaurant = restaurantMapper.findById(req.restaurantId());
        if (restaurant != null) {
            supportMapper.insertNotification(restaurant.ownerMemberId(), title, body);
        }
    }

    private AutoPayRequest requireOwned(Long ownerMemberId, Long requestId) {
        Restaurant restaurant = restaurantMapper.findByOwner(ownerMemberId);
        AutoPayRequest req = autoPayMapper.findById(requestId);
        if (restaurant == null || req == null || !req.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return req;
    }
}
