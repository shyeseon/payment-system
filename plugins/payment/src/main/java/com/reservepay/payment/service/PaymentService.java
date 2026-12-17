package com.reservepay.payment.service;

import com.reservepay.contracts.Members;
import com.reservepay.contracts.Notifications;
import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.OrderStatus;
import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.Reservations.OrderInfo;
import com.reservepay.contracts.SharedErrors;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.model.Payment;
import com.reservepay.payment.model.PaymentErrors;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 예약금 승인과 `확인 중` 해소 — 명세 4.2, 4.5.
 * 고객이 결제창에서 인증한 결제를, 결제 인증(13.5)을 확인한 뒤 서버가 승인한다.
 * 외부(PG) 호출은 DB 트랜잭션 밖에서 하고, DB 반영은 전부 조건부 UPDATE라
 * 같은 결과가 여러 경로(브라우저 복귀, 재조회)로 들어와도 한 번만 반영된다.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 재조회 간격: 10초, 30초, 1분, 2분, 5분, 이후 5분마다 — 명세 17.2 */
    private static final int[] REQUERY_DELAY_SECONDS = {10, 30, 60, 120, 300};
    static final Duration CONFIRMING_TTL = Duration.ofMinutes(30); // 명세 4.5
    /** 승인·청구 요청이 진행 중인 동안은 재조회하지 않음 (PG 응답 제한 60초보다 길게) */
    static final Duration IN_FLIGHT = Duration.ofSeconds(90);

    private final PaymentMapper paymentMapper;
    private final Reservations reservations;
    private final OperationLog operationLog;
    private final Notifications notifications;
    private final PgRouter pgRouter;
    private final Members members;
    private final TransactionTemplate transactionTemplate;

    public PaymentService(PaymentMapper paymentMapper, Reservations reservations, OperationLog operationLog,
                          ObjectProvider<Notifications> notifications,
                          PgRouter pgRouter, Members members,
                          TransactionTemplate transactionTemplate) {
        this.paymentMapper = paymentMapper;
        this.reservations = reservations;
        this.operationLog = operationLog;
        this.notifications = notifications.getIfAvailable(() -> Notifications.NONE);
        this.pgRouter = pgRouter;
        this.members = members;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 결제창 복귀 후 승인 요청 — 4.2의 6~8단계. 첫 승인에는 결제 인증 토큰 필요 (13.5).
     * pgPaymentKey와 amount는 결제창이 돌려준 값. 금액은 주문 금액과 다르면 승인하지 않는다
     */
    public Map<String, Object> confirm(Long memberId, Long orderId, String confirmationToken,
                                       String pgPaymentKey, Long amount) {
        OrderInfo order = reservations.findOrder(orderId);
        if (order == null || !order.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Payment payment = paymentMapper.findByOrderId(orderId).stream()
                .filter(p -> Payment.KIND_DEPOSIT.equals(p.kind())).findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.COM_0004));
        if (Payment.APPROVED.equals(payment.status()) && order.confirmed()) {
            return view(order.status(), payment.status()); // 멱등 (6.7)
        }
        if (Payment.CONFIRMING.equals(payment.status())) {
            return resolve(payment, requery(payment)); // `확인 중` 재확인에는 인증을 다시 요구하지 않음
        }
        if (!Payment.PENDING.equals(payment.status())) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        if (amount != null && !amount.equals(payment.amount())) {
            throw new ApiException(PaymentErrors.PAY_3001); // 결제창 금액 변조. 아직 승인 전이라 돈은 움직이지 않음
        }
        boolean keyMissing = pgPaymentKey == null || pgPaymentKey.isBlank();
        if (keyMissing && pgRouter.get(payment.pgChannel()).requiresPgPaymentKey()) {
            throw new ApiException(ErrorCode.COM_0001, Map.of("pgPaymentKey", "결제창 인증을 먼저 완료해야 합니다."));
        }
        transactionTemplate.executeWithoutResult(tx -> {
            members.consumePaymentAuth(memberId, "ORDER", orderId, payment.amount(), confirmationToken);
            Instant now = Instant.now();
            if (paymentMapper.startConfirm(payment.id(), keyMissing ? null : pgPaymentKey,
                    now.plus(CONFIRMING_TTL), now.plus(IN_FLIGHT)) == 0) {
                throw new ApiException(SharedErrors.RSV_2004); // 그사이 좌석 선점이 만료됨
            }
        });
        Payment started = paymentMapper.findById(payment.id());
        return resolve(started, approve(started));
    }

    private PgResult approve(Payment payment) {
        return pgRouter.call(payment.pgChannel(), pg -> pg.confirm(payment.pgRef(), payment.amount()));
    }

    /** 조회. 결제 인증을 통과해 승인을 요청했는데 PG에 아직 승인 전으로 남아 있으면 같은 멱등키로 다시 승인한다 */
    private PgResult requery(Payment payment) {
        PgResult result = pgRouter.call(payment.pgChannel(), pg -> pg.getPayment(payment.pgRef()));
        if (result.status() == PgStatus.AUTHENTICATED && Payment.CONFIRMING.equals(payment.status())) {
            return approve(payment);
        }
        return result;
    }

    /** PG 결과 판정 — 명세 4.5 표 */
    private Map<String, Object> resolve(Payment payment, PgResult result) {
        OrderInfo order = reservations.findOrder(payment.orderId());
        switch (result.status()) {
            case APPROVED, PARTIAL_CANCELED -> {
                if (!payment.amount().equals(result.amount())) {
                    // 금액 불일치 → 수동 확인 큐 (4.5). 재조회는 멈추되 좌석은 유지
                    if (paymentMapper.markConfirming(payment.id(), "AMOUNT_MISMATCH",
                            Instant.now().plus(CONFIRMING_TTL), null) > 0) {
                        operationLog.review("AMOUNT_MISMATCH", "PAYMENT", payment.id(),
                                "주문 " + payment.amount() + " / PG " + result.amount());
                    }
                    throw new ApiException(PaymentErrors.PAY_3001);
                }
                if (order.awaitingPayment() && confirmOrder(order, payment, result)) {
                    return view(OrderStatus.CONFIRMED, Payment.APPROVED);
                }
                order = reservations.findOrder(order.id());
                if (order.closedWithoutPayment()) {
                    voidApproval(payment, result); // 승인됐지만 좌석 만료·주문 취소 (4.5)
                }
                return view(order.status(), paymentMapper.findById(payment.id()).status());
            }
            case FAILED, CANCELED -> {
                transactionTemplate.executeWithoutResult(tx -> {
                    if (paymentMapper.markFailed(payment.id(), rawJson(result)) > 0
                            && reservations.failPayment(payment.orderId())) { // 실패, 좌석 해제 (4.5)
                        operationLog.history(payment.orderId(), payment.id(), "PAYMENT_FAILED", OrderStatus.PENDING_PAYMENT,
                                OrderStatus.PAYMENT_FAILED, "PG:" + payment.pgChannel(), result.raw());
                    }
                });
                throw new ApiException(PaymentErrors.PAY_3002);
            }
            default -> {
                // 내역 없음(기한 전)과 알 수 없는 응답은 계속 확인 (4.5, 6.3). 좌석 선점 유지
                // 일정은 첫 승인 요청과 예정된 재조회만 바꾼다. 고객이 반복해서 확인해도 다음 재조회가 밀리지 않게 하고,
                // 수동 확인 큐로 넘어간 건(예정 시각 없음)은 재조회를 되살리지 않는다
                boolean firstAttempt = "CONFIRM_REQUESTED".equals(payment.confirmingReason());
                if (payment.nextRequeryAt() != null
                        && (firstAttempt || !payment.nextRequeryAt().isAfter(Instant.now()))) {
                    Instant next = Instant.now().plusSeconds(
                            REQUERY_DELAY_SECONDS[Math.min(payment.requeryCount(), REQUERY_DELAY_SECONDS.length - 1)]);
                    paymentMapper.markConfirming(payment.id(),
                            result.status() == PgStatus.NOT_FOUND ? "NO_RECORD" : "UNKNOWN_RESPONSE",
                            Instant.now().plus(CONFIRMING_TTL), next);
                }
                throw new ApiException(SharedErrors.PAY_3003);
            }
        }
    }

    /** 결제 승인과 예약 확정은 함께 반영되거나 함께 취소된다. 이미 다른 경로가 반영했으면 false */
    private boolean confirmOrder(OrderInfo order, Payment payment, PgResult result) {
        return Boolean.TRUE.equals(transactionTemplate.execute(tx -> {
            if (paymentMapper.markApproved(payment.id(), result.pgPaymentKey(), result.pgTxId(),
                    captureDate(result), result.installmentMonths(), rawJson(result)) == 0) {
                return false;
            }
            if (!reservations.confirmPaid(order.id())) {
                tx.setRollbackOnly();
                return false;
            }
            operationLog.history(order.id(), payment.id(), "PAYMENT_APPROVED",
                    OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED, "PG:" + payment.pgChannel(), result.pgTxId());
            if (result.installmentMonths() != null && result.installmentMonths() > payment.maxInstallmentMonths()) {
                // 제한은 결제창에만 걸려 있어 화면을 조작하면 넘을 수 있다. 받는 금액은 같으므로 취소하지 않고 알린다
                operationLog.review("INSTALLMENT_OVER_LIMIT", "PAYMENT", payment.id(),
                        "허용 " + payment.maxInstallmentMonths() + "개월 / 실제 " + result.installmentMonths() + "개월");
            }
            notifications.send(order.memberId(), "예약 확정",
                    "예약금 " + payment.amount() + "원 결제가 완료되어 예약이 확정되었습니다.");
            return true;
        }));
    }

    /** 쓸 수 없게 된 승인을 취소한다. 취소가 확인되지 않으면 수동 확인 큐로 */
    void voidApproval(Payment payment, PgResult approved) {
        PgClient.PgRef ref = new PgClient.PgRef(payment.paymentKey(),
                approved.pgPaymentKey() != null ? approved.pgPaymentKey() : payment.pgPaymentKey());
        PgResult canceled = pgRouter.call(payment.pgChannel(), pg -> pg.cancel(ref, approved.amount(),
                approved.amount(), "주문 무효 자동 취소", "void-" + payment.paymentKey()));
        if (canceled.status() == PgStatus.CANCELED) {
            paymentMapper.markFailed(payment.id(), "{\"reason\":\"VOID_ORDER_AUTO_CANCELED\"}");
            operationLog.history(payment.orderId(), payment.id(), "LATE_APPROVAL_AUTO_CANCELED",
                    null, null, "SYSTEM", null);
        } else {
            log.error("auto-cancel failed paymentKey={} status={}", payment.paymentKey(), canceled.status());
            paymentMapper.stopRequery(payment.id());
            operationLog.review("PAYMENT_UNRESOLVED", "PAYMENT", payment.id(),
                    "무효 승인 자동 취소 실패: " + canceled.raw());
        }
    }

    /**
     * 웹훅은 보조 경로 — 명세 4.5. 재조회를 앞당기는 신호로만 쓰고 본문의 상태는 믿지 않는다.
     * 결제 인증 전(PENDING)인 결제는 웹훅으로 승인하지 않는다 (13.5)
     */
    public void handleEvent(String paymentKey) {
        Payment payment = paymentKey == null ? null : paymentMapper.findByKey(paymentKey);
        if (payment == null) {
            return;
        }
        if (Payment.CONFIRMING.equals(payment.status())) {
            paymentMapper.requeryNow(payment.id());
        } else if (Payment.FAILED.equals(payment.status())) {
            // 실패 처리한 결제에 뒤늦게 승인이 오면 자동 취소 (4.5)
            PgResult result = pgRouter.call(payment.pgChannel(), pg -> pg.getPayment(payment.pgRef()));
            if (result.status() == PgStatus.APPROVED) {
                voidApproval(payment, result);
            }
        }
    }

    /** 예약금 `확인 중` 재조회 작업 — 재조회가 주 경로 (4.5). 식사비는 자동결제 플러그인이 처리 */
    @Scheduled(fixedDelay = 10_000)
    public void requeryConfirming() {
        for (Payment payment : paymentMapper.findRequeryDue(Payment.KIND_DEPOSIT)) {
            if (payment.confirmDeadline() != null && Instant.now().isAfter(payment.confirmDeadline())) {
                // 기한 30분 초과 → 수동 확인 큐. 판정까지 좌석 유지 (4.5)
                paymentMapper.stopRequery(payment.id());
                operationLog.review("PAYMENT_UNRESOLVED", "PAYMENT", payment.id(),
                        "확인 중 30분 초과: " + payment.confirmingReason());
                continue;
            }
            try {
                resolve(payment, requery(payment));
            } catch (ApiException ignored) {
                // 판정 결과가 실패/확인 중이어도 작업은 계속
            } catch (Exception e) {
                log.error("requery failed paymentKey={}", payment.paymentKey(), e);
            }
        }
    }

    /** 매입 기준일: PG 승인 시각 기준. 자정 무렵 승인이 PG 내역과 다른 날로 잡히지 않게 한다 */
    static LocalDate captureDate(PgResult result) {
        return result.approvedAt() == null ? Kst.today() : Kst.dateOf(result.approvedAt());
    }

    static String rawJson(PgResult result) {
        return MAPPER.writeValueAsString(Map.of("pgStatus", result.status().name(),
                "raw", result.raw() == null ? "" : result.raw()));
    }

    private static Map<String, Object> view(String orderStatus, String paymentStatus) {
        return Map.of("orderStatus", orderStatus, "paymentStatus", paymentStatus);
    }
}
