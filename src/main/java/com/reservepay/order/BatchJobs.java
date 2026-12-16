package com.reservepay.order;

import com.reservepay.common.ApiException;
import com.reservepay.member.MemberMapper;
import com.reservepay.payment.Payment;
import com.reservepay.payment.PaymentMapper;
import com.reservepay.payment.PaymentService;
import com.reservepay.payment.RefundService;
import com.reservepay.payment.WebhookService;
import com.reservepay.restaurant.RestaurantMapper;
import com.reservepay.support.SupportMapper;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대기 테이블 기반 비동기 작업 — 설계서 6.8. 비동기 작업은 메모리가 아니라 DB에 먼저 기록돼 있다.
 */
@Component
public class BatchJobs {

    private static final Logger log = LoggerFactory.getLogger(BatchJobs.class);
    private static final int AUTO_CONFIRM_AFTER_DAYS = 3; // 자동 처리 기한: 예약일 +3일 (4.3 권장값)

    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final RestaurantMapper restaurantMapper;
    private final PaymentMapper paymentMapper;
    private final PaymentService paymentService;
    private final RefundService refundService;
    private final WebhookService.PaymentEventMapper eventMapper;
    private final MemberMapper memberMapper;
    private final SupportMapper supportMapper;
    private final TransactionTemplate transactionTemplate;

    public BatchJobs(OrderMapper orderMapper, OrderService orderService, RestaurantMapper restaurantMapper,
                     PaymentMapper paymentMapper, PaymentService paymentService, RefundService refundService,
                     WebhookService.PaymentEventMapper eventMapper, MemberMapper memberMapper,
                     SupportMapper supportMapper, TransactionTemplate transactionTemplate) {
        this.orderMapper = orderMapper;
        this.orderService = orderService;
        this.restaurantMapper = restaurantMapper;
        this.paymentMapper = paymentMapper;
        this.paymentService = paymentService;
        this.refundService = refundService;
        this.eventMapper = eventMapper;
        this.memberMapper = memberMapper;
        this.supportMapper = supportMapper;
        this.transactionTemplate = transactionTemplate;
    }

    /** 좌석 선점 만료 — 1분 주기 (7장 4단계, 17.1) */
    @Scheduled(fixedDelay = 60_000)
    public void expireHolds() {
        for (Order order : orderMapper.findExpiredHolds()) {
            try {
                List<Payment> payments = paymentMapper.findByOrderId(order.id());
                boolean confirming = payments.stream().anyMatch(p -> Payment.CONFIRMING.equals(p.status()));
                if (confirming) {
                    continue; // 결제가 확인 중이면 좌석 선점을 풀지 않음 (4.5)
                }
                transactionTemplate.executeWithoutResult(tx -> {
                    for (Payment p : payments) {
                        if (Payment.PENDING.equals(p.status()) && paymentMapper.expirePending(p.id()) == 0) {
                            tx.setRollbackOnly(); // 그사이 승인 요청이 시작됨 → 만료하지 않음
                            return;
                        }
                    }
                    if (orderMapper.transition(order.id(), Order.PENDING_PAYMENT, Order.EXPIRED) > 0) {
                        restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
                        supportMapper.insertHistory(order.id(), null, "HOLD_EXPIRED",
                                Order.PENDING_PAYMENT, Order.EXPIRED, "SYSTEM", null);
                    }
                });
            } catch (Exception e) {
                log.error("hold expiry failed orderId={}", order.id(), e);
            }
        }
    }

    /** `확인 중` 재조회 — 주 경로 (4.5) */
    @Scheduled(fixedDelay = 10_000)
    public void requeryConfirming() {
        paymentService.requeryConfirming();
    }

    /** 웹훅 처리 — 저장만 동기, 처리는 비동기 (6.8) */
    @Scheduled(fixedDelay = 10_000)
    public void processWebhookEvents() {
        eventMapper.findUnprocessed().forEach(event -> {
            try {
                paymentService.handleEvent(event.paymentKey());
            } catch (Exception e) {
                log.error("webhook event failed id={}", event.id(), e);
            } finally {
                eventMapper.markProcessed(event.id());
            }
        });
    }

    /** 환불 재시도 (17.2) */
    @Scheduled(fixedDelay = 60_000)
    public void refundRetry() {
        refundService.retryDue();
    }

    /**
     * 하루 한 번: 예약일 지난 건 확정 대기 전환 + 기한 지난 미확정 건 자동 처리 — 설계서 4.3.
     * 노쇼는 자동 처리하지 않는다. 예약금이 있으면 방문으로 보고 전액 환불, 없으면 그대로 종료.
     */
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void dailyOrderSweepScheduled() {
        dailyOrderSweep();
    }

    public Map<String, Object> dailyOrderSweep() {
        int moved = orderMapper.sweepToAwaitingConfirm();
        List<Order> overdue = orderMapper.findAwaitingOverdue(
                Instant.now().minus(AUTO_CONFIRM_AFTER_DAYS, ChronoUnit.DAYS));
        int autoConfirmed = 0;
        for (Order order : overdue) {
            try {
                orderService.confirmVisit(order, "SYSTEM", null); // 처리 주체: 시스템으로 기록 (4.3)
                autoConfirmed++;
            } catch (ApiException e) {
                log.warn("auto confirm skipped orderId={} {}", order.id(), e.getMessage());
            } catch (Exception e) {
                log.error("auto confirm failed orderId={}", order.id(), e);
            }
        }
        log.info("order sweep movedToAwaiting={} autoConfirmed={}", moved, autoConfirmed);
        return Map.of("movedToAwaiting", moved, "autoConfirmed", autoConfirmed);
    }

    /** 만료 토큰 정리 */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void cleanupExpiredTokens() {
        memberMapper.deleteExpiredTokens();
    }
}
