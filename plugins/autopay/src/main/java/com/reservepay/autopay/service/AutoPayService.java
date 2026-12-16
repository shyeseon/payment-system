package com.reservepay.autopay.service;

import com.reservepay.autopay.mapper.AutoPayMapper;
import com.reservepay.autopay.mapper.BillingKeyMapper;
import com.reservepay.autopay.model.AutoPayErrors;
import com.reservepay.autopay.model.AutoPayRequest;
import com.reservepay.autopay.model.BillingKey;
import com.reservepay.contracts.CardCharges;
import com.reservepay.contracts.CardCharges.Charge;
import com.reservepay.contracts.Members;
import com.reservepay.contracts.Notifications;
import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.Points;
import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.Reservations.OrderInfo;
import com.reservepay.contracts.Reservations.RestaurantInfo;
import com.reservepay.contracts.SettlementLedger;
import com.reservepay.contracts.SharedErrors;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import com.reservepay.core.common.Money;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 매장 자동결제 — 명세 5장.
 * 사장님이 금액 입력 → 승인 대기(5분) → 고객이 결제 인증 → 포인트 예약 → 카드 청구 → 성공 시 포인트 확정.
 * PG 호출은 DB 트랜잭션 밖에서, 혼합 결제 실패는 보상(포인트 예약 해제)으로 처리 (5.4).
 */
@Service
public class AutoPayService {

    private static final Logger log = LoggerFactory.getLogger(AutoPayService.class);
    private static final Duration APPROVE_TTL = Duration.ofMinutes(5); // 승인 만료 (5.1)
    /** 이 시간까지 결과를 모르면 현장 결제로 안내하고, 나중에 승인으로 확인되면 자동 취소 (5.3) */
    private static final Duration CHARGE_WAIT = Duration.ofMinutes(3);
    private static final int POINT_EARN_BPS = 100; // 적립: 자동결제 금액의 1% — 미정(20.1), 권장값

    private final AutoPayMapper autoPayMapper;
    private final BillingKeyMapper billingKeyMapper;
    private final Reservations reservations;
    private final CardCharges charges;
    private final Members members;
    private final Points points;
    private final SettlementLedger settlementLedger;
    private final OperationLog operationLog;
    private final Notifications notifications;
    private final TextEncryptor textEncryptor;
    private final TransactionTemplate transactionTemplate;

    public AutoPayService(AutoPayMapper autoPayMapper, BillingKeyMapper billingKeyMapper, Reservations reservations,
                          CardCharges charges, Members members, ObjectProvider<Points> points,
                          ObjectProvider<SettlementLedger> settlementLedger, OperationLog operationLog,
                          ObjectProvider<Notifications> notifications,
                          TextEncryptor textEncryptor, TransactionTemplate transactionTemplate) {
        this.autoPayMapper = autoPayMapper;
        this.billingKeyMapper = billingKeyMapper;
        this.reservations = reservations;
        this.charges = charges;
        this.members = members;
        this.points = points.getIfAvailable(() -> Points.NONE);
        this.settlementLedger = settlementLedger.getIfAvailable(() -> SettlementLedger.NONE);
        this.operationLog = operationLog;
        this.notifications = notifications.getIfAvailable(() -> Notifications.NONE);
        this.textEncryptor = textEncryptor;
        this.transactionTemplate = transactionTemplate;
    }

    public List<AutoPayRequest> memberRequests(Long memberId) {
        return autoPayMapper.findByMember(memberId);
    }

    public List<AutoPayRequest> ownerRequests(Long ownerMemberId) {
        RestaurantInfo restaurant = reservations.findRestaurantByOwner(ownerMemberId);
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return autoPayMapper.findByRestaurant(restaurant.id());
    }

    /** 사장님이 금액 입력 → 승인 대기 생성 + 고객 푸시 — 명세 5.3의 1~2단계 */
    public Map<String, Object> create(Long ownerMemberId, Long orderId, long amount) {
        RestaurantInfo restaurant = reservations.findRestaurantByOwner(ownerMemberId);
        OrderInfo order = reservations.findOrder(orderId);
        if (restaurant == null || order == null || !order.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (!order.autoPay() || !order.chargeable()) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        BillingKey key = billingKeyMapper.findActive(order.memberId());
        if (key == null) {
            throw new ApiException(SharedErrors.RSV_2006); // 실패 카드 교체 전까지 자동결제 막음 (5.3)
        }
        Long id;
        try {
            id = autoPayMapper.insert(orderId, restaurant.id(), order.memberId(), amount, key.id(),
                    Instant.now().plus(APPROVE_TTL));
        } catch (DuplicateKeyException e) {
            throw new ApiException(SharedErrors.RSV_2002); // 이미 승인 대기 중인 요청이 있음
        }
        // 푸시에는 식당 이름, 금액, 승인 화면 링크만 (5.3)
        notifications.send(order.memberId(), "결제 요청",
                restaurant.name() + " " + amount + "원", "/#autopay-" + id);
        operationLog.history(orderId, null, "AUTOPAY_REQUESTED", null, AutoPayRequest.PENDING_APPROVAL,
                "OWNER:" + ownerMemberId, amount + "원");
        return Map.of("requestId", id, "status", AutoPayRequest.PENDING_APPROVAL,
                "expiresAt", Instant.now().plus(APPROVE_TTL).toString());
    }

    /** 고객 승인 — 명세 5.3의 3~5단계. 인증 토큰은 요청 ID와 금액에 묶여 있다 */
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
            throw new ApiException(SharedErrors.RSV_2004);
        }
        long cardAmount = req.amount() - pointAmount;
        BillingKey key = cardAmount > 0 ? billingKeyMapper.findActive(memberId) : null;
        if (cardAmount > 0 && key == null) {
            throw new ApiException(SharedErrors.RSV_2006);
        }
        // 복호화에 실패하면 아무것도 기록하지 않고 끝나도록 청구를 시작하기 전에 한다
        String billingKey = key == null ? null : textEncryptor.decrypt(key.billingKeyEnc());

        // 청구 전에 한 트랜잭션으로: 인증 소비 → 포인트 예약 → 결제 행(결제 ID) 기록 → 청구 중 전이(중복 승인 방지)
        Charge charge = transactionTemplate.execute(tx -> {
            members.consumePaymentAuth(memberId, "AUTO_PAY", requestId, req.amount(), confirmationToken);
            points.reserve(memberId, pointAmount);
            Charge started = cardAmount > 0 ? charges.start(req.orderId(), cardAmount, key.pgChannel()) : null;
            if (autoPayMapper.startCharge(requestId, pointAmount, cardAmount, started == null ? null : started.paymentId(),
                    key == null ? null : key.id()) == 0) {
                throw new ApiException(SharedErrors.RSV_2004);
            }
            if (cardAmount == 0) {
                points.confirmUse(memberId, pointAmount, requestId);
                autoPayMapper.transition(requestId, AutoPayRequest.CHARGING, AutoPayRequest.PAID);
            }
            return started;
        });
        AutoPayRequest charging = autoPayMapper.findById(requestId);
        PgResult result = null;
        if (charge == null) {
            afterPaid(charging);
        } else {
            String orderName = reservations.findRestaurant(req.restaurantId()).name() + " 식사비";
            // PG 호출은 트랜잭션 밖 (4.2 원칙). 빌링키는 발급한 채널에서만 쓸 수 있다 (5.2)
            result = charges.charge(charge, billingKey, memberId, orderName);
            settleCharge(charging, charge, result);
        }
        AutoPayRequest done = autoPayMapper.findById(requestId);
        if (AutoPayRequest.FAILED.equals(done.status())) {
            throw new ApiException(AutoPayErrors.PAY_3008);
        }
        if (!AutoPayRequest.PAID.equals(done.status())) {
            throw new ApiException(SharedErrors.PAY_3003); // 확인 중: 재조회 작업이 이어서 처리
        }
        Map<String, Object> view = new HashMap<>();
        view.put("requestId", requestId);
        view.put("status", AutoPayRequest.PAID);
        view.put("pointAmount", pointAmount);
        view.put("cardAmount", cardAmount);
        view.put("pgTxId", result == null ? null : result.pgTxId());
        return view;
    }

    /** 청구 결과 반영. 승인 요청 직후와 재조회 작업이 함께 쓰며, 조건부 UPDATE라 한 번만 반영된다 */
    private void settleCharge(AutoPayRequest req, Charge charge, PgResult result) {
        boolean charging = AutoPayRequest.CHARGING.equals(req.status());
        boolean expired = Instant.now().isAfter(charge.deadline());
        switch (result.status()) {
            case APPROVED -> {
                if (result.amount() == null || result.amount() != charge.amount()) {
                    charges.stopChecking(charge);
                    operationLog.review("AMOUNT_MISMATCH", "PAYMENT", charge.paymentId(),
                            "청구 " + charge.amount() + " / PG " + result.amount());
                } else if (charging) {
                    if (completeCharge(req, charge, result)) {
                        afterPaid(req);
                    }
                } else {
                    charges.voidApproval(charge, result); // 현장 결제로 안내한 뒤 확인된 승인 (5.3)
                }
            }
            case FAILED, CANCELED -> {
                charges.fail(charge, result);
                if (charging) {
                    // 카드 거절: 카드 차단, 자동 재청구하지 않음 (5.3)
                    failCharge(req, result.raw(), true, "카드 결제가 거절되었습니다. 현장 결제를 이용하고, 카드를 변경하기 전까지 자동결제를 쓸 수 없습니다.");
                }
            }
            default -> {
                if (charging && Instant.now().isAfter(req.decidedAt().plus(CHARGE_WAIT))) {
                    failCharge(req, "CHARGE_TIMEOUT", false, "결제 결과를 확인하지 못했습니다. 현장 결제를 이용해 주세요. 카드가 승인된 것으로 확인되면 자동으로 취소됩니다.");
                }
                if (!expired) {
                    charges.checkLater(charge, "CHARGE_" + result.status(), Instant.now().plus(Duration.ofSeconds(30)));
                } else if (result.status() == PgStatus.NOT_FOUND) {
                    charges.fail(charge, result); // PG에 청구 내역이 없음
                } else {
                    charges.stopChecking(charge);
                    operationLog.review("AUTOPAY_UNRESOLVED", "PAYMENT", charge.paymentId(),
                            "자동결제 확인 중 30분 초과: 주문 " + req.orderId());
                }
            }
        }
    }

    private boolean completeCharge(AutoPayRequest req, Charge charge, PgResult result) {
        return Boolean.TRUE.equals(transactionTemplate.execute(tx -> {
            if (!charges.approve(charge, result)) {
                return false;
            }
            if (autoPayMapper.transition(req.id(), AutoPayRequest.CHARGING, AutoPayRequest.PAID) == 0) {
                tx.setRollbackOnly();
                return false;
            }
            points.confirmUse(req.memberId(), req.pointAmount(), req.id());
            return true;
        }));
    }

    private void afterPaid(AutoPayRequest req) {
        settlementLedger.addMeal(reservations.findOrder(req.orderId()), req.paymentId(), req.amount());
        points.earn(req.memberId(), Money.rate(req.amount(), POINT_EARN_BPS), req.id());
        operationLog.history(req.orderId(), req.paymentId(), "AUTOPAY_PAID", AutoPayRequest.CHARGING,
                AutoPayRequest.PAID, "MEMBER:" + req.memberId(),
                "포인트 " + req.pointAmount() + "원 + 카드 " + req.cardAmount() + "원");
        notifications.send(req.memberId(), "결제 완료", req.amount() + "원 결제가 완료되었습니다.");
        notifyOwner(req, "자동결제 완료", req.amount() + "원 결제가 완료되었습니다. (주문 " + req.orderId() + ")");
    }

    /** 응답을 못 받았거나 청구 중 서버가 멈춘 건을 PG 조회로 해소 — 명세 5.3, 5.4 */
    @Scheduled(fixedDelay = 10_000)
    public void requeryCharging() {
        for (Charge charge : charges.findDue()) {
            try {
                settleCharge(autoPayMapper.findByPaymentId(charge.paymentId()), charge, charges.lookup(charge));
            } catch (Exception e) {
                log.error("autopay requery failed paymentKey={}", charge.paymentKey(), e);
            }
        }
    }

    /** 고객 거절: 요청 취소, 사장님은 금액을 고쳐 다시 요청 — 명세 5.3 */
    public Map<String, Object> decline(Long memberId, Long requestId) {
        AutoPayRequest req = autoPayMapper.findById(requestId);
        if (req == null || !req.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (autoPayMapper.transition(requestId, AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.DECLINED) == 0) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        operationLog.history(req.orderId(), null, "AUTOPAY_DECLINED", AutoPayRequest.PENDING_APPROVAL,
                AutoPayRequest.DECLINED, "MEMBER:" + memberId, null);
        notifyOwner(req, "결제 거절", "고객이 " + req.amount() + "원 결제 요청을 거절했습니다. 금액 확인 후 다시 요청하거나 현장 결제로 진행하세요.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.DECLINED);
    }

    /** 사장님 취소: 금액을 잘못 입력. 승인 전이라 결제 취소가 필요 없다 — 명세 5.3 */
    public Map<String, Object> cancel(Long ownerMemberId, Long requestId) {
        AutoPayRequest req = requireOwned(ownerMemberId, requestId);
        if (autoPayMapper.transition(requestId, AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.CANCELED) == 0) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        operationLog.history(req.orderId(), null, "AUTOPAY_CANCELED", AutoPayRequest.PENDING_APPROVAL,
                AutoPayRequest.CANCELED, "OWNER:" + ownerMemberId, null);
        notifications.send(req.memberId(), "결제 요청 취소", "매장에서 결제 요청을 취소했습니다.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.CANCELED);
    }

    /** 자동결제 환불: 전액만, 카드 취소와 포인트 복구를 한 번의 요청으로 — 명세 5.4 */
    public Map<String, Object> refund(Long ownerMemberId, Long requestId) {
        AutoPayRequest req = requireOwned(ownerMemberId, requestId);
        if (autoPayMapper.transition(requestId, AutoPayRequest.PAID, AutoPayRequest.REFUNDED) == 0) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        if (req.cardAmount() > 0 && req.paymentId() != null) {
            charges.refund(req.orderId(), req.paymentId(), req.cardAmount(),
                    "AUTO_PAY", "autopay-refund-" + requestId);
        }
        points.restore(req.memberId(), req.pointAmount(), requestId);
        boolean earnReverted = points.revertEarn(req.memberId(),
                Money.rate(req.amount(), POINT_EARN_BPS), requestId);
        if (!settlementLedger.cancelMeal(req.orderId())) {
            // 이미 지급·보류된 원장은 자동 보정하지 않는다 (16.3 원칙)
            operationLog.review("SETTLE_ADJUST", "ORDER", req.orderId(),
                    "자동결제 환불: 지급·보류된 원장 " + req.amount() + "원 수동 조정 필요");
        }
        operationLog.history(req.orderId(), req.paymentId(), "AUTOPAY_REFUNDED", AutoPayRequest.PAID,
                AutoPayRequest.REFUNDED, "OWNER:" + ownerMemberId,
                "카드 " + req.cardAmount() + "원 + 포인트 " + req.pointAmount() + "원"
                        + (earnReverted ? "" : ", 적립 회수 불가(이미 사용)"));
        notifications.send(req.memberId(), "결제 환불",
                req.amount() + "원이 환불됩니다. 포인트는 즉시 복구되었습니다.");
        return Map.of("requestId", requestId, "status", AutoPayRequest.REFUNDED);
    }

    /** 승인 만료 — 명세 5.3: 5분 안에 응답 없음 → 만료, 현장 결제 안내 */
    @Scheduled(fixedDelay = 15_000)
    public void expireDue() {
        autoPayMapper.expireDue().forEach(req -> {
            operationLog.history(req.orderId(), null, "AUTOPAY_EXPIRED", AutoPayRequest.PENDING_APPROVAL,
                    AutoPayRequest.EXPIRED, "SYSTEM", null);
            notifications.send(req.memberId(), "결제 요청 만료",
                    "승인 시간이 지나 요청이 만료되었습니다. 현장 결제를 이용해 주세요.");
            notifyOwner(req, "결제 요청 만료", "고객 응답이 없어 요청이 만료되었습니다. 현장 결제로 진행하세요.");
        });
    }

    private void expire(AutoPayRequest req) {
        if (autoPayMapper.transition(req.id(), AutoPayRequest.PENDING_APPROVAL, AutoPayRequest.EXPIRED) > 0) {
            notifications.send(req.memberId(), "결제 요청 만료",
                    "승인 시간이 지나 요청이 만료되었습니다. 현장 결제를 이용해 주세요.");
        }
    }

    /** 카드 청구 실패 보상: 포인트 예약 해제, 실패 카드 표시, 현장 결제 안내 — 명세 5.3, 5.4 */
    private void failCharge(AutoPayRequest req, String reason, boolean blockCard, String customerMessage) {
        boolean failed = Boolean.TRUE.equals(transactionTemplate.execute(tx -> {
            if (autoPayMapper.markFailed(req.id(), reason) == 0) {
                return false;
            }
            points.release(req.memberId(), req.pointAmount());
            if (blockCard) {
                billingKeyMapper.block(req.billingKeyId(), reason);
            }
            return true;
        }));
        if (!failed) {
            return;
        }
        operationLog.history(req.orderId(), req.paymentId(), "AUTOPAY_FAILED", AutoPayRequest.CHARGING,
                AutoPayRequest.FAILED, "SYSTEM", reason);
        notifications.send(req.memberId(), "결제 실패", customerMessage);
        notifyOwner(req, "자동결제 실패", "카드 결제가 완료되지 않았습니다. 현장 결제로 진행하세요.");
    }

    private void notifyOwner(AutoPayRequest req, String title, String body) {
        RestaurantInfo restaurant = reservations.findRestaurant(req.restaurantId());
        if (restaurant != null) {
            notifications.send(restaurant.ownerMemberId(), title, body);
        }
    }

    private AutoPayRequest requireOwned(Long ownerMemberId, Long requestId) {
        RestaurantInfo restaurant = reservations.findRestaurantByOwner(ownerMemberId);
        AutoPayRequest req = autoPayMapper.findById(requestId);
        if (restaurant == null || req == null || !req.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return req;
    }
}
