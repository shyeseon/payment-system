package com.reservepay.payment.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.payment.dto.ConfirmPaymentRequest;
import com.reservepay.payment.service.CheckoutService;
import com.reservepay.payment.service.PaymentService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Validated
public class PaymentController {

    private final PaymentService paymentService;
    private final CheckoutService checkoutService;

    public PaymentController(PaymentService paymentService, CheckoutService checkoutService) {
        this.paymentService = paymentService;
        this.checkoutService = checkoutService;
    }

    @GetMapping("/payments/checkout-config")
    public Map<String, Object> checkoutConfig(@RequestParam(required = false) String channel,
                                              HttpServletRequest request) {
        return checkoutService.config(AuthFilter.requireMember(request).id(), channel);
    }

    /** 결제창 복귀 후 확정 — 주소의 성공 여부는 믿지 않고 서버가 PG에 승인을 요청 (12.2). 첫 확정에는 결제 인증 필요 (13.5) */
    @PostMapping("/orders/{id}/confirm-payment")
    public Map<String, Object> confirmPayment(@PathVariable Long id,
                                              @RequestBody(required = false) @Validated ConfirmPaymentRequest req,
                                              HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        if (req == null) {
            req = new ConfirmPaymentRequest(null, null, null);
        }
        return paymentService.confirm(member.id(), id, req.confirmationToken(), req.pgPaymentKey(), req.amount());
    }
}
