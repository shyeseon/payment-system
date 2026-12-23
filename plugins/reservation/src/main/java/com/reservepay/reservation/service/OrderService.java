package com.reservepay.reservation.service;

import com.reservepay.contracts.AutoPayRequirement;
import com.reservepay.contracts.Deposits;
import com.reservepay.contracts.Deposits.Deposit;
import com.reservepay.contracts.Notifications;
import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.OrderStatus;
import com.reservepay.contracts.RateLimiter;
import com.reservepay.contracts.SeatCounter;
import com.reservepay.contracts.SettlementLedger;
import com.reservepay.contracts.SharedErrors;
import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.reservation.mapper.OrderMapper;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.Order;
import com.reservepay.reservation.model.ReservationErrors;
import com.reservepay.reservation.model.Restaurant;
import com.reservepay.reservation.model.RestaurantPolicy;
import com.reservepay.reservation.model.SeatSlot;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {

    private static final Duration HOLD_TTL = Duration.ofMinutes(10);   // 좌석 선점 만료 (17.1)
    private static final int NO_DEPOSIT_MAX_ACTIVE = 3;                // 예약금 없는 예약 동시 보유 (4.6 권장값)
    private static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(1); // 예약 시도는 회원당 분당 10회 (17.3)

    private final OrderMapper orderMapper;
    private final RestaurantMapper restaurantMapper;
    private final Deposits deposits;
    private final SettlementLedger settlementLedger;
    private final List<AutoPayRequirement> autoPayRequirements;
    private final OperationLog operationLog;
    private final Notifications notifications;
    private final TransactionTemplate transactionTemplate;
    private final int feeRateBps;
    private final boolean confirmBeforeSlot;
    private final SeatCounter seatCounter;
    private final RateLimiter rateLimiter;
    private final int attemptsPerMinute;
    private final boolean onePerDay;

    public OrderService(OrderMapper orderMapper, RestaurantMapper restaurantMapper, Deposits deposits,
                        ObjectProvider<SettlementLedger> settlementLedger,
                        ObjectProvider<AutoPayRequirement> autoPayRequirements, OperationLog operationLog,
                        ObjectProvider<Notifications> notifications,
                        TransactionTemplate transactionTemplate,
                        @Value("${reservepay.fee-rate-bps:300}") int feeRateBps,
                        @Value("${reservepay.reservation.confirm-before-slot:false}") boolean confirmBeforeSlot,
                        ObjectProvider<SeatCounter> seatCounter, ObjectProvider<RateLimiter> rateLimiter,
                        @Value("${reservepay.reservation.attempts-per-minute:10}") int attemptsPerMinute,
                        @Value("${reservepay.reservation.one-per-day:true}") boolean onePerDay) {
        this.orderMapper = orderMapper;
        this.restaurantMapper = restaurantMapper;
        this.deposits = deposits;
        this.settlementLedger = settlementLedger.getIfAvailable(() -> SettlementLedger.NONE);
        this.autoPayRequirements = autoPayRequirements.stream().toList();
        this.operationLog = operationLog;
        this.notifications = notifications.getIfAvailable(() -> Notifications.NONE);
        this.transactionTemplate = transactionTemplate;
        this.feeRateBps = feeRateBps;
        this.confirmBeforeSlot = confirmBeforeSlot;
        this.seatCounter = seatCounter.getIfAvailable(() -> SeatCounter.NONE);
        this.rateLimiter = rateLimiter.getIfAvailable(RateLimiter.Local::new);
        this.attemptsPerMinute = attemptsPerMinute;
        this.onePerDay = onePerDay;
    }

    /**
     * 주문 생성 — 명세 4.2, 7장.
     * 요청 제한 → 좌석 카운터에서 먼저 선점 → 성공한 요청만 DB 트랜잭션으로. 카운터를 쓸 수 없으면 바로 DB로 간다.
     * 좌석의 최종 판정은 DB의 조건부 UPDATE가 한다
     */
    public Map<String, Object> create(Long memberId, Long slotId, int headcount, String idempotencyKey,
                                      String method, boolean autoPay) {
        if (!rateLimiter.allow("order:" + memberId, attemptsPerMinute, ATTEMPT_WINDOW)) {
            throw new ApiException(ReservationErrors.RSV_2011);
        }
        SeatCounter.Hold hold = seatCounter.tryHold(slotId, headcount, () -> remainingInDb(slotId));
        if (hold == SeatCounter.Hold.FULL) {
            // 이미 성공한 요청을 다시 보낸 것이면 그 결과를 돌려준다 (4.2 원칙)
            Order existing = orderMapper.findByIdempotencyKey(memberId, idempotencyKey);
            if (existing != null) {
                return toCreateResponse(existing);
            }
            throw new ApiException(ReservationErrors.RSV_2001);
        }
        boolean seatTaken = false;
        try {
            Created created = transactionTemplate.execute(
                    tx -> createInTx(memberId, slotId, headcount, idempotencyKey, method, autoPay));
            seatTaken = created.isNew();
            return created.response();
        } catch (ApiException e) {
            // DB에 좌석이 없었다면 카운터가 실제보다 컸던 것이라 되돌리지 않는다
            seatTaken = e.errorCode == ReservationErrors.RSV_2001;
            throw e;
        } finally {
            if (hold == SeatCounter.Hold.HELD && !seatTaken) {
                seatCounter.release(slotId, headcount);
            }
        }
    }

    private int remainingInDb(Long slotId) {
        SeatSlot slot = restaurantMapper.findSlotById(slotId);
        return slot == null ? -1 : slot.totalSeats() - slot.reservedCount();
    }

    /** isNew: 이번 요청이 좌석을 차지했는지. 같은 멱등성 키의 재요청이면 false */
    private record Created(Map<String, Object> response, boolean isNew) {}

    private Created createInTx(Long memberId, Long slotId, int headcount, String idempotencyKey,
                               String method, boolean autoPay) {
        // 멱등성 키 확인을 선점보다 먼저 (4.2 원칙)
        Order existing = orderMapper.findByIdempotencyKey(memberId, idempotencyKey);
        if (existing != null) {
            return new Created(toCreateResponse(existing), false);
        }

        SeatSlot slot = restaurantMapper.findSlotById(slotId);
        if (slot == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (slot.slotAt().isBefore(Instant.now())) {
            throw new ApiException(ReservationErrors.RSV_2003); // 구매 가능 여부 확인
        }
        // 같은 식당에 같은 날 예약은 한 건만. 동시에 들어온 요청은 잠금으로 줄을 세운 뒤 센다
        if (onePerDay) {
            orderMapper.lockMemberRestaurant(memberId, slot.restaurantId());
            if (orderMapper.countActiveSameDay(memberId, slot.restaurantId(), slot.slotAt()) > 0) {
                throw new ApiException(ReservationErrors.RSV_2012);
            }
        }
        RestaurantPolicy policy = restaurantMapper.findCurrentPolicy(slot.restaurantId());
        long deposit = (long) (policy == null ? 0 : policy.depositPerPerson()) * headcount;

        if (deposit == 0 && orderMapper.countActiveNoDeposit(memberId) >= NO_DEPOSIT_MAX_ACTIVE) {
            throw new ApiException(ReservationErrors.RSV_2005);
        }
        if (autoPay && policy != null && !policy.autoPayEnabled()) {
            throw new ApiException(ReservationErrors.RSV_2010); // 식당이 자동결제를 쓰지 않음 (6.4)
        }
        if (autoPay && !canAutoPay(memberId)) {
            // 자동결제 신청 조건: 카드 등록 + 푸시 구독. 없으면 안내하고 현장 결제로 (5.2)
            throw new ApiException(SharedErrors.RSV_2006);
        }

        // 좌석 선점: 조건부 UPDATE (7장 1단계). 실패하면 트랜잭션 롤백으로 함께 풀림
        if (restaurantMapper.holdSeats(slotId, headcount) == 0) {
            throw new ApiException(ReservationErrors.RSV_2001);
        }

        String status = deposit == 0 ? OrderStatus.CONFIRMED : OrderStatus.PENDING_PAYMENT; // 예약금 없으면 바로 확정 (4.6)
        Instant holdExpiresAt = deposit == 0 ? null : Instant.now().plus(HOLD_TTL);
        Long orderId;
        try {
            orderId = orderMapper.insert(memberId, slot.restaurantId(), slotId, slot.slotAt(), headcount,
                    deposit, feeRateBps, RefundPolicy.DEFAULT_RULE_JSON, status, idempotencyKey, holdExpiresAt,
                    autoPay);
        } catch (DuplicateKeyException e) {
            throw new ApiException(SharedErrors.RSV_2002); // 동시 중복 요청: 롤백으로 선점도 해제
        }

        if (deposit > 0) {
            deposits.create(orderId, method, deposit);
        }
        operationLog.history(orderId, null, "ORDER_CREATED", null, status, "MEMBER:" + memberId, null);
        if (deposit == 0) {
            notifications.send(memberId, "예약 확정", "예약금 없는 예약이 확정되었습니다.");
        }
        return new Created(toCreateResponse(orderMapper.findById(orderId)), true);
    }

    /** 조건을 확인할 플러그인이 하나라도 빠져 있으면 신청할 수 없다 */
    private boolean canAutoPay(Long memberId) {
        return Arrays.stream(AutoPayRequirement.Kind.values()).allMatch(kind -> autoPayRequirements.stream()
                .anyMatch(r -> r.kind() == kind && r.satisfiedBy(memberId)));
    }

    /** 취소 — 명세 4.4. 주문 ID로만 받고, 주문에 복사해 둔 환불 규정으로 계산 */
    public Map<String, Object> cancel(Long memberId, Long orderId, String refundKey) {
        Order order = requireMine(memberId, orderId);
        if (OrderStatus.PENDING_PAYMENT.equals(order.status())) {
            return cancelBeforePayment(order);
        }
        long refundAmount = RefundPolicy.refundAmount(order.refundRule(), order.depositAmount(),
                Kst.dateOf(order.slotAt()), Kst.today());
        long penalty = order.depositAmount() - refundAmount;

        doCancelTx(order, refundAmount, penalty);

        String refundStatus = null;
        if (order.depositAmount() > 0) {
            Deposit deposit = deposits.findApproved(orderId);
            if (deposit != null) {
                if (refundAmount > 0) {
                    refundStatus = deposits.refund(orderId, deposit.paymentId(), refundAmount, "CANCEL", refundKey);
                }
                if (penalty > 0) {
                    // 늦은 취소 위약금: 남은 금액 − 수수료가 식당 몫 (16.1)
                    settlementLedger.addPenalty(ReservationsAdapter.toInfo(order), deposit.paymentId(),
                            SettlementLedger.LATE_CANCEL_PENALTY, penalty);
                }
            }
        }
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", orderId);
        result.put("refundAmount", refundAmount);
        result.put("penalty", penalty);
        result.put("refundStatus", refundStatus);
        return result;
    }

    /**
     * 결제 전 취소. 돈이 움직이지 않았으므로 환불도 위약금도 없고, 선점 만료와 같은 방식으로 결제를 닫고 좌석을 돌려준다.
     * 승인 요청이 이미 PG로 나갔으면 결과를 모르므로 취소하지 않는다.
     */
    private Map<String, Object> cancelBeforePayment(Order order) {
        transactionTemplate.executeWithoutResult(tx -> {
            if (!deposits.expire(order.id())) {
                throw new ApiException(ReservationErrors.RSV_2013);
            }
            if (orderMapper.transition(order.id(), OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELED) == 0) {
                throw new ApiException(SharedErrors.RSV_2004);
            }
            restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
            AfterCommit.run(() -> seatCounter.release(order.seatSlotId(), order.headcount()));
            operationLog.history(order.id(), null, "ORDER_CANCELED", OrderStatus.PENDING_PAYMENT, OrderStatus.CANCELED,
                    "MEMBER:" + order.memberId(), "결제 전 취소");
        });
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.id());
        result.put("refundAmount", 0L);
        result.put("penalty", 0L);
        result.put("refundStatus", null);
        return result;
    }

    /** 상태 전이와 좌석 반환을 한 트랜잭션으로. PG 호출(환불)은 이 밖에서 한다 (4.2 원칙) */
    private void doCancelTx(Order order, long refundAmount, long penalty) {
        transactionTemplate.executeWithoutResult(tx -> {
            if (orderMapper.transition(order.id(), OrderStatus.CONFIRMED, OrderStatus.CANCELED) == 0) {
                throw new ApiException(SharedErrors.RSV_2004);
            }
            restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
            operationLog.history(order.id(), null, "ORDER_CANCELED", OrderStatus.CONFIRMED, OrderStatus.CANCELED,
                    "MEMBER:" + order.memberId(), "환불 " + refundAmount + "원, 위약금 " + penalty + "원");
            notifications.send(order.memberId(), "예약 취소",
                    "예약이 취소되었습니다. 환불 예정 금액 " + refundAmount + "원");
        });
        seatCounter.release(order.seatSlotId(), order.headcount());
    }

    public Map<String, Object> confirmVisitByOwner(Long ownerMemberId, Long orderId) {
        Order order = requireOwned(ownerMemberId, orderId);
        requireSlotStarted(order);
        return confirmVisit(order, "OWNER", ownerMemberId);
    }

    /** 방문과 노쇼는 예약 시간이 지나야 알 수 있다 */
    private void requireSlotStarted(Order order) {
        if (!confirmBeforeSlot && order.slotAt().isAfter(Instant.now())) {
            throw new ApiException(ReservationErrors.RSV_2007);
        }
    }

    /** 방문 확정 — 명세 4.3. actor: OWNER | SYSTEM */
    Map<String, Object> confirmVisit(Order order, String actor, Long actorMemberId) {
        if (orderMapper.confirmVisitOrNoShow(order.id(), OrderStatus.VISITED, actor) == 0) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        operationLog.history(order.id(), null, "VISIT_CONFIRMED", order.status(), OrderStatus.VISITED, actor, null);
        operationLog.audit(actorMemberId, "VISIT_CONFIRM", "ORDER", order.id().toString(), "actor=" + actor);

        String refundStatus = null;
        if (order.depositAmount() > 0) {
            Deposit deposit = deposits.findApproved(order.id());
            if (deposit != null && deposit.remainingCancelable() > 0) {
                // 방문 확정 → 즉시 전액 환불, 실패하면 재시도 대기로 (4.3)
                refundStatus = deposits.refund(order.id(), deposit.paymentId(), deposit.remainingCancelable(),
                        "SYSTEM".equals(actor) ? "AUTO_VISIT" : "VISIT", "visit-" + order.id());
            }
        }
        notifications.send(order.memberId(), "방문 확인",
                order.depositAmount() > 0 ? "방문이 확인되어 예약금 전액 환불이 진행됩니다." : "방문이 확인되었습니다.");
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.id());
        result.put("status", OrderStatus.VISITED);
        result.put("refundStatus", refundStatus);
        return result;
    }

    /** 노쇼는 식당이 돈을 가져가는 처리라 사장님만 (4.3) */
    public Map<String, Object> confirmNoShow(Long ownerMemberId, Long orderId) {
        Order order = requireOwned(ownerMemberId, orderId);
        requireSlotStarted(order);
        if (orderMapper.confirmVisitOrNoShow(order.id(), OrderStatus.NO_SHOW, "OWNER") == 0) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        operationLog.history(order.id(), null, "NOSHOW_CONFIRMED", order.status(), OrderStatus.NO_SHOW, "OWNER", null);
        operationLog.audit(ownerMemberId, "NOSHOW_CONFIRM", "ORDER", order.id().toString(), null);
        if (order.depositAmount() > 0) {
            Deposit deposit = deposits.findApproved(order.id());
            if (deposit != null) {
                // 노쇼 위약금: 예약금 − 수수료 (16.1). 환불 없음
                settlementLedger.addPenalty(ReservationsAdapter.toInfo(order), deposit.paymentId(),
                        SettlementLedger.NOSHOW_PENALTY, order.depositAmount());
            }
        }
        notifications.send(order.memberId(), "노쇼 처리", "방문하지 않아 예약금이 환불되지 않습니다.");
        return Map.of("orderId", order.id(), "status", OrderStatus.NO_SHOW);
    }

    /** 확정 정정: 운영자만, 감사 기록 — 명세 4.3 */
    public Map<String, Object> revertConfirm(Long adminId, Long orderId) {
        Order order = orderMapper.findById(orderId);
        if (order == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (OrderStatus.VISITED.equals(order.status())) {
            // 방문 확정 환불이 이미 나간 건은 자동 정정 불가 → 수동 처리
            if (deposits.refunds(orderId).stream().anyMatch(Deposits.RefundView::done)) {
                throw new ApiException(SharedErrors.RSV_2004, Map.of("reason", "환불 완료 건은 수동 처리 필요"));
            }
        } else if (!OrderStatus.NO_SHOW.equals(order.status())) {
            throw new ApiException(SharedErrors.RSV_2004);
        }
        transactionTemplate.executeWithoutResult(tx -> {
            if (orderMapper.transition(orderId, order.status(), OrderStatus.AWAITING_CONFIRM) == 0) {
                throw new ApiException(SharedErrors.RSV_2004); // 그사이 다른 요청이 처리함
            }
            if (OrderStatus.NO_SHOW.equals(order.status()) && order.depositAmount() > 0
                    && !settlementLedger.cancelNoShowPenalty(orderId)) {
                // 이미 지급·보류된 원장은 자동 보정하지 않는다 (16.3 원칙)
                operationLog.review("SETTLE_ADJUST", "ORDER", orderId,
                        "노쇼 확정 정정: 지급·보류된 위약금 " + order.depositAmount() + "원 수동 조정 필요");
            }
            operationLog.audit(adminId, "CONFIRM_REVERT", "ORDER", orderId.toString(),
                    order.status() + " -> AWAITING_CONFIRM");
            operationLog.history(orderId, null, "CONFIRM_REVERTED", order.status(), OrderStatus.AWAITING_CONFIRM,
                    "ADMIN", null);
        });
        return Map.of("orderId", orderId, "status", OrderStatus.AWAITING_CONFIRM, "reverted", true);
    }

    // ---- 조회 ----

    public List<Map<String, Object>> myOrders(Long memberId) {
        return orderMapper.findByMember(memberId).stream().map(this::toView).toList();
    }

    public Map<String, Object> detail(Long memberId, Long orderId) {
        Map<String, Object> view = toView(requireMine(memberId, orderId));
        view.put("payments", deposits.payments(orderId));
        view.put("refunds", deposits.refunds(orderId).stream().map(r -> Map.of(
                "amount", r.amount(), "reason", r.reason(), "status", r.status())).toList());
        return view;
    }

    public List<Map<String, Object>> ownerOrders(Long ownerMemberId, LocalDate date) {
        Restaurant restaurant = requireRestaurant(ownerMemberId);
        Instant from = date.atStartOfDay(Kst.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(Kst.ZONE).toInstant();
        return orderMapper.findByRestaurantBetween(restaurant.id(), from, to).stream()
                .map(o -> Map.<String, Object>of(
                        "orderId", o.id(), "slotAt", o.slotAt().toString(), "headcount", o.headcount(),
                        "depositAmount", o.depositAmount(), "status", o.status(),
                        "confirmedBy", o.confirmedBy() == null ? "" : o.confirmedBy()))
                .toList();
    }

    private Order requireMine(Long memberId, Long orderId) {
        Order order = orderMapper.findById(orderId);
        if (order == null || !order.memberId().equals(memberId)) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return order;
    }

    /** 테넌트는 식당: 모든 조회·조치에 내 식당 조건 — 명세 13.3 */
    private Restaurant requireRestaurant(Long ownerMemberId) {
        Restaurant restaurant = restaurantMapper.findByOwner(ownerMemberId);
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return restaurant;
    }

    private Order requireOwned(Long ownerMemberId, Long orderId) {
        Restaurant restaurant = requireRestaurant(ownerMemberId);
        Order order = orderMapper.findById(orderId);
        if (order == null || !order.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return order;
    }

    private Map<String, Object> toView(Order order) {
        Map<String, Object> view = new HashMap<>();
        view.put("orderId", order.id());
        view.put("restaurantId", order.restaurantId());
        view.put("restaurantName", restaurantMapper.findById(order.restaurantId()).name());
        view.put("slotAt", order.slotAt().toString());
        view.put("headcount", order.headcount());
        view.put("depositAmount", order.depositAmount());
        view.put("status", order.status());
        return view;
    }

    private Map<String, Object> toCreateResponse(Order order) {
        Map<String, Object> result = new HashMap<>();
        result.put("orderId", order.id());
        result.put("status", order.status());
        result.put("depositAmount", order.depositAmount());
        if (OrderStatus.PENDING_PAYMENT.equals(order.status())) {
            Deposit deposit = deposits.find(order.id());
            result.put("paymentKey", deposit == null ? null : deposit.paymentKey());
            result.put("pgChannel", deposit == null ? null : deposit.pgChannel());
            result.put("maxInstallmentMonths", deposit == null ? 0 : deposit.maxInstallmentMonths());
            result.put("holdExpiresAt", order.holdExpiresAt());
        }
        return result;
    }
}
