package com.reservepay.order;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import com.reservepay.payment.PaymentMapper;
import com.reservepay.payment.PaymentService;
import com.reservepay.payment.RefundMapper;
import com.reservepay.restaurant.RestaurantMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
@Validated
public class OrderController {

    private final OrderService orderService;
    private final OrderMapper orderMapper;
    private final PaymentService paymentService;
    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;
    private final RestaurantMapper restaurantMapper;

    public OrderController(OrderService orderService, OrderMapper orderMapper, PaymentService paymentService,
                           PaymentMapper paymentMapper, RefundMapper refundMapper, RestaurantMapper restaurantMapper) {
        this.orderService = orderService;
        this.orderMapper = orderMapper;
        this.paymentService = paymentService;
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
        this.restaurantMapper = restaurantMapper;
    }

    public record CreateRequest(@NotNull Long slotId,
                                @Min(1) @Max(20) int headcount,
                                @NotBlank @Size(max = 64) String idempotencyKey,
                                @Pattern(regexp = "CARD|EASY_PAY") String method,
                                Boolean autoPay) {}

    @PostMapping
    public Map<String, Object> create(@RequestBody @Validated CreateRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return orderService.create(member.id(), req.slotId(), req.headcount(), req.idempotencyKey(),
                req.method() == null ? "CARD" : req.method(), Boolean.TRUE.equals(req.autoPay()));
    }

    /** pgPaymentKey, amount: 결제창이 성공 주소에 붙여 돌려준 값 */
    public record ConfirmPaymentRequest(String confirmationToken, @Size(max = 200) String pgPaymentKey, Long amount) {}

    /** 결제창 복귀 후 확정 — 주소의 성공 여부는 믿지 않고 서버가 PG에 승인을 요청 (12.2). 첫 확정에는 결제 인증 필요 (13.5) */
    @PostMapping("/{id}/confirm-payment")
    public Map<String, Object> confirmPayment(@PathVariable Long id,
                                              @RequestBody(required = false) @Validated ConfirmPaymentRequest req,
                                              HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        if (req == null) {
            req = new ConfirmPaymentRequest(null, null, null);
        }
        return paymentService.confirm(member.id(), id, req.confirmationToken(), req.pgPaymentKey(), req.amount());
    }

    public record CancelRequest(@NotBlank @Size(max = 64) String refundKey) {}

    @PostMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @RequestBody @Validated CancelRequest req,
                                      HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return orderService.cancel(member.id(), id, req.refundKey());
    }

    @GetMapping("/my")
    public List<Map<String, Object>> my(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return orderMapper.findByMember(member.id()).stream().map(this::toView).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        Order order = orderMapper.findById(id);
        if (order == null || !order.memberId().equals(member.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        Map<String, Object> view = toView(order);
        view.put("payments", paymentMapper.findByOrderId(id).stream().map(p -> Map.of(
                "paymentKey", p.paymentKey(), "amount", p.amount(), "status", p.status(),
                "method", p.method(), "remainingCancelable", p.remainingCancelable())).toList());
        view.put("refunds", refundMapper.findByOrder(id).stream().map(r -> Map.of(
                "amount", r.amount(), "reason", r.reason(), "status", r.status())).toList());
        return view;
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
}
