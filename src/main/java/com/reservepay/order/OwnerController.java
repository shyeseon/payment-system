package com.reservepay.order;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.common.Kst;
import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import com.reservepay.restaurant.Restaurant;
import com.reservepay.restaurant.RestaurantMapper;
import com.reservepay.settlement.SettlementMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 사장님 화면: 예약 목록, 방문·노쇼 확정, 정산 조회 — 설계서 2장 */
@RestController
@RequestMapping("/api/v1/owner")
public class OwnerController {

    private final OrderMapper orderMapper;
    private final OrderService orderService;
    private final RestaurantMapper restaurantMapper;
    private final SettlementMapper settlementMapper;

    public OwnerController(OrderMapper orderMapper, OrderService orderService,
                           RestaurantMapper restaurantMapper, SettlementMapper settlementMapper) {
        this.orderMapper = orderMapper;
        this.orderService = orderService;
        this.restaurantMapper = restaurantMapper;
        this.settlementMapper = settlementMapper;
    }

    @GetMapping("/orders")
    public List<Map<String, Object>> orders(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                            HttpServletRequest request) {
        Restaurant restaurant = myRestaurant(request);
        Instant from = date.atStartOfDay(Kst.ZONE).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(Kst.ZONE).toInstant();
        return orderMapper.findByRestaurantBetween(restaurant.id(), from, to).stream()
                .map(o -> Map.<String, Object>of(
                        "orderId", o.id(), "slotAt", o.slotAt().toString(), "headcount", o.headcount(),
                        "depositAmount", o.depositAmount(), "status", o.status(),
                        "confirmedBy", o.confirmedBy() == null ? "" : o.confirmedBy()))
                .toList();
    }

    @PostMapping("/orders/{id}/visit")
    public Map<String, Object> visit(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return orderService.confirmVisit(ownedOrder(id, request), "OWNER", member.id());
    }

    @PostMapping("/orders/{id}/noshow")
    public Map<String, Object> noshow(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return orderService.confirmNoShow(ownedOrder(id, request), member.id());
    }

    @GetMapping("/settlements")
    public Map<String, Object> settlements(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                           HttpServletRequest request) {
        Restaurant restaurant = myRestaurant(request);
        List<SettlementMapper.Ledger> ledgers = settlementMapper.findLedgers(restaurant.id(), from, to);
        return Map.of(
                "ledgers", ledgers.stream().map(l -> Map.of(
                        "orderId", l.orderId(), "entryType", l.entryType(), "gross", l.grossAmount(),
                        "fee", l.feeAmount(), "net", l.netAmount(), "eventDate", l.eventDate().toString(),
                        "dueDate", l.dueDate().toString(), "status", l.status())).toList(),
                "payouts", settlementMapper.findPayoutsByRestaurant(restaurant.id()).stream().map(p -> Map.of(
                        "payoutDate", p.payoutDate().toString(), "amount", p.amount(), "status", p.status(),
                        "failReason", p.failReason() == null ? "" : p.failReason())).toList());
    }

    /** 테넌트는 식당: 모든 조회·조치에 내 식당 조건 — 설계서 13.3 */
    private Restaurant myRestaurant(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        Restaurant restaurant = restaurantMapper.findByOwner(member.id());
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return restaurant;
    }

    private Order ownedOrder(Long orderId, HttpServletRequest request) {
        Restaurant restaurant = myRestaurant(request);
        Order order = orderMapper.findById(orderId);
        if (order == null || !order.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return order;
    }
}
