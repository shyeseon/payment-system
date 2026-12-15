package com.reservepay.payment;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Kst;
import com.reservepay.order.Order;
import com.reservepay.order.OrderMapper;
import com.reservepay.restaurant.RestaurantMapper;
import com.reservepay.support.SupportMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 결제 확정과 `확인 중` 해소 — 설계서 4.2, 4.5.
 * 외부(PG) 호출은 DB 트랜잭션 밖에서 하고, DB 반영은 전부 조건부 UPDATE라
 * 같은 결과가 여러 경로(브라우저 복귀, 웹훅, 재조회)로 들어와도 한 번만 반영된다.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    /** 재조회 간격: 10초, 30초, 1분, 2분, 5분, 이후 5분마다 — 설계서 17.2 */
    private static final int[] REQUERY_DELAY_SECONDS = {10, 30, 60, 120, 300};
    private static final Duration CONFIRMING_TTL = Duration.ofMinutes(30); // 설계서 4.5

    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final RestaurantMapper restaurantMapper;
    private final SupportMapper supportMapper;
    private final PgClient pgClient;
    private final com.reservepay.member.PayAuthService payAuthService;

    public PaymentService(PaymentMapper paymentMapper, OrderMapper orderMapper,
                          RestaurantMapper restaurantMapper, SupportMapper supportMapper, PgClient pgClient,
                          com.reservepay.member.PayAuthService payAuthService) {
        this.paymentMapper = paymentMapper;
        this.orderMapper = orderMapper;
        this.restaurantMapper = restaurantMapper;
        this.supportMapper = supportMapper;
        this.pgClient = pgClient;
        this.payAuthService = payAuthService;
    }

    /** 결제창 복귀 후 확정 요청 — 4.2의 6~8단계. 첫 확정에는 결제 인증 토큰 필요 (13.5) */
    public Map<String, Object> confirm(Long memberId, Long orderId, String confirmationToken) {
        Order order = orderMapper.findById(orderId);
        if (order == null || !order.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Payment payment = activePayment(orderId);
        if (payment == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (Payment.APPROVED.equals(payment.status()) && Order.CONFIRMED.equals(order.status())) {
            return Map.of("orderStatus", Order.CONFIRMED, "paymentStatus", Payment.APPROVED); // 멱등 (6.7)
        }
        if (Payment.PENDING.equals(payment.status())) {
            // 토큰은 주문과 금액에 묶여 있고 한 번만 쓴다. `확인 중` 재확인에는 다시 요구하지 않음
            payAuthService.consume(memberId, "ORDER", orderId, payment.amount(), confirmationToken);
        }
        return resolve(payment, safeGetPayment(payment.paymentKey()));
    }

    Payment activePayment(Long orderId) {
        return paymentMapper.findByOrderId(orderId).stream().findFirst().orElse(null);
    }

    PgClient.PgResult safeGetPayment(String paymentKey) {
        try {
            return pgClient.getPayment(paymentKey);
        } catch (Exception e) {
            log.warn("pg query failed paymentKey={}", paymentKey, e);
            return PgClient.PgResult.unknown(e.getClass().getSimpleName()); // 응답 없음 → 확인 중 (9.3)
        }
    }

    /** PG 조회 결과 판정 — 설계서 4.5 표 그대로 */
    public Map<String, Object> resolve(Payment payment, PgClient.PgResult result) {
        Order order = orderMapper.findById(payment.orderId());
        switch (result.status()) {
            case APPROVED, PARTIAL_CANCELED -> {
                if (result.amount() == null || result.amount() != payment.amount().longValue()) {
                    // 금액 불일치 → 수동 확인 큐 (4.5). 재조회는 멈추되 좌석은 유지
                    paymentMapper.markConfirming(payment.id(), "AMOUNT_MISMATCH", Instant.now().plus(CONFIRMING_TTL), null);
                    paymentMapper.stopRequery(payment.id());
                    supportMapper.insertManualReview("AMOUNT_MISMATCH", "PAYMENT", payment.id(),
                            "주문 " + payment.amount() + " / PG " + result.amount());
                    throw new ApiException(ErrorCode.PAY_3001);
                }
                if (Order.PENDING_PAYMENT.equals(order.status())) {
                    int updated = paymentMapper.markApproved(payment.id(), result.pgTxId(), Kst.today(),
                            rawJson(result));
                    if (updated > 0) {
                        orderMapper.transition(order.id(), Order.PENDING_PAYMENT, Order.CONFIRMED);
                        supportMapper.insertHistory(order.id(), payment.id(), "PAYMENT_APPROVED",
                                Order.PENDING_PAYMENT, Order.CONFIRMED, "PG:" + pgClient.channel(), result.pgTxId());
                        supportMapper.insertNotification(order.memberId(), "예약 확정",
                                "예약금 " + payment.amount() + "원 결제가 완료되어 예약이 확정되었습니다.");
                    }
                    return Map.of("orderStatus", Order.CONFIRMED, "paymentStatus", Payment.APPROVED);
                }
                if (Order.CANCELED.equals(order.status()) || Order.EXPIRED.equals(order.status())
                        || Order.PAYMENT_FAILED.equals(order.status())) {
                    // 승인됐지만 좌석 만료·주문 취소 → 결제 취소 후 실패 처리 (4.5)
                    try {
                        pgClient.cancel(payment.paymentKey(), result.amount(), "주문 무효 자동 취소");
                    } catch (Exception e) {
                        log.error("auto-cancel failed paymentKey={}", payment.paymentKey(), e);
                        supportMapper.insertManualReview("PAYMENT_UNRESOLVED", "PAYMENT", payment.id(),
                                "무효 주문 자동 취소 실패");
                    }
                    paymentMapper.markFailed(payment.id(), "{\"reason\":\"VOID_ORDER_AUTO_CANCELED\"}");
                    supportMapper.insertHistory(order.id(), payment.id(), "LATE_APPROVAL_AUTO_CANCELED",
                            null, order.status(), "SYSTEM", null);
                    return Map.of("orderStatus", order.status(), "paymentStatus", Payment.FAILED);
                }
                return Map.of("orderStatus", order.status(), "paymentStatus", payment.status());
            }
            case FAILED, CANCELED -> {
                int updated = paymentMapper.markFailed(payment.id(), rawJson(result));
                if (updated > 0 && Order.PENDING_PAYMENT.equals(order.status())) {
                    if (orderMapper.transition(order.id(), Order.PENDING_PAYMENT, Order.PAYMENT_FAILED) > 0) {
                        restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount()); // 실패, 좌석 해제 (4.5)
                    }
                    supportMapper.insertHistory(order.id(), payment.id(), "PAYMENT_FAILED",
                            Order.PENDING_PAYMENT, Order.PAYMENT_FAILED, "PG:" + pgClient.channel(), null);
                }
                throw new ApiException(ErrorCode.PAY_3002);
            }
            case NOT_FOUND, UNKNOWN -> {
                // 내역 없음(기한 전)과 알 수 없는 응답은 계속 확인 (4.5, 6.3). 좌석 선점 유지
                Instant next = Instant.now().plusSeconds(
                        REQUERY_DELAY_SECONDS[Math.min(payment.requeryCount(), REQUERY_DELAY_SECONDS.length - 1)]);
                paymentMapper.markConfirming(payment.id(),
                        result.status() == PgClient.PgStatus.NOT_FOUND ? "NO_RECORD" : "UNKNOWN_RESPONSE",
                        Instant.now().plus(CONFIRMING_TTL), next);
                throw new ApiException(ErrorCode.PAY_3003);
            }
            default -> throw new ApiException(ErrorCode.PAY_2999);
        }
    }

    /** 웹훅은 보조 경로: 재조회를 앞당기는 신호로만 쓴다 — 설계서 4.5 */
    public void handleEvent(String paymentKey) {
        if (paymentKey == null) {
            return;
        }
        Payment payment = paymentMapper.findByKey(paymentKey);
        if (payment == null) {
            return;
        }
        if (Payment.PENDING.equals(payment.status()) || Payment.CONFIRMING.equals(payment.status())) {
            try {
                resolve(payment, safeGetPayment(paymentKey));
            } catch (ApiException ignored) {
                // 판정 결과가 실패/확인 중이어도 이벤트 처리는 끝낸다
            }
        } else if (Payment.FAILED.equals(payment.status())) {
            // 실패 처리한 주문에 뒤늦게 승인이 오면 자동 취소 (4.5)
            PgClient.PgResult result = safeGetPayment(paymentKey);
            if (result.status() == PgClient.PgStatus.APPROVED) {
                try {
                    pgClient.cancel(paymentKey, result.amount(), "실패 처리 후 늦은 승인 자동 취소");
                    supportMapper.insertHistory(payment.orderId(), payment.id(), "LATE_APPROVAL_AUTO_CANCELED",
                            null, null, "SYSTEM", null);
                } catch (Exception e) {
                    supportMapper.insertManualReview("PAYMENT_UNRESOLVED", "PAYMENT", payment.id(),
                            "늦은 승인 자동 취소 실패");
                }
            }
        }
    }

    /** `확인 중` 재조회 작업 — 재조회가 주 경로 (4.5) */
    public void requeryConfirming() {
        for (Payment payment : paymentMapper.findRequeryDue()) {
            if (payment.confirmDeadline() != null && Instant.now().isAfter(payment.confirmDeadline())) {
                // 기한 30분 초과 → 수동 확인 큐. 판정까지 좌석 유지 (4.5)
                paymentMapper.stopRequery(payment.id());
                supportMapper.insertManualReview("PAYMENT_UNRESOLVED", "PAYMENT", payment.id(),
                        "확인 중 30분 초과: " + payment.confirmingReason());
                continue;
            }
            try {
                resolve(payment, safeGetPayment(payment.paymentKey()));
            } catch (ApiException ignored) {
                // 판정 결과가 실패/확인 중이어도 작업은 계속
            }
        }
    }

    private String rawJson(PgClient.PgResult result) {
        return "{\"pgStatus\":\"" + result.status() + "\",\"raw\":\"" + (result.raw() == null ? "" : result.raw()) + "\"}";
    }
}
