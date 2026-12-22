package com.reservepay.reservation.service;

import com.reservepay.contracts.Deposits;
import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.OrderStatus;
import com.reservepay.contracts.SeatCounter;
import com.reservepay.core.exception.ApiException;
import com.reservepay.reservation.mapper.OrderMapper;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.Order;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 주문 정기 작업: 좌석 선점 만료, 예약일이 지난 주문 정리 */
@Component
public class OrderBatch {

    private static final Logger log = LoggerFactory.getLogger(OrderBatch.class);
    private static final int AUTO_CONFIRM_AFTER_DAYS = 3; // 자동 처리 기한: 예약일 +3일 (4.3 권장값)

    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final RestaurantMapper restaurantMapper;
    private final Deposits deposits;
    private final OperationLog operationLog;
    private final TransactionTemplate transactionTemplate;
    private final SeatCounter seatCounter;

    public OrderBatch(OrderMapper orderMapper, OrderService orderService, RestaurantMapper restaurantMapper,
                      Deposits deposits, OperationLog operationLog, TransactionTemplate transactionTemplate,
                      ObjectProvider<SeatCounter> seatCounter) {
        this.orderMapper = orderMapper;
        this.orderService = orderService;
        this.restaurantMapper = restaurantMapper;
        this.deposits = deposits;
        this.operationLog = operationLog;
        this.transactionTemplate = transactionTemplate;
        this.seatCounter = seatCounter.getIfAvailable(() -> SeatCounter.NONE);
    }

    /** 좌석 선점 만료 — 1분 주기 (7장 4단계, 17.1) */
    @Scheduled(fixedDelay = 60_000)
    public void expireHolds() {
        for (Order order : orderMapper.findExpiredHolds()) {
            try {
                transactionTemplate.executeWithoutResult(tx -> {
                    if (!deposits.expire(order.id())) {
                        tx.setRollbackOnly(); // 결제가 확인 중이면 좌석 선점을 풀지 않음 (4.5)
                        return;
                    }
                    if (orderMapper.transition(order.id(), OrderStatus.PENDING_PAYMENT, OrderStatus.EXPIRED) > 0) {
                        restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
                        AfterCommit.run(() -> seatCounter.release(order.seatSlotId(), order.headcount()));
                        operationLog.history(order.id(), null, "HOLD_EXPIRED",
                                OrderStatus.PENDING_PAYMENT, OrderStatus.EXPIRED, "SYSTEM", null);
                    }
                });
            } catch (Exception e) {
                log.error("hold expiry failed orderId={}", order.id(), e);
            }
        }
    }

    /**
     * 하루 한 번: 예약일 지난 건 확정 대기 전환 + 기한 지난 미확정 건 자동 처리 — 명세 4.3.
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
}
