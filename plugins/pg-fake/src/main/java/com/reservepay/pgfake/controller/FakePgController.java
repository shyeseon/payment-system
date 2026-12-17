package com.reservepay.pgfake.controller;

import com.reservepay.pgfake.dto.CheckoutRequest;
import com.reservepay.pgfake.dto.IssueBillingKeyRequest;
import com.reservepay.pgfake.service.FakeCheckoutService;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가짜 PG의 "결제창". 고객이 결제창에서 인증하는 행위를 흉내 낸다.
 * 외부 시스템 흉내이므로 우리 서비스의 인증·권한을 적용하지 않는다.
 */
@RestController
@RequestMapping("/fakepg")
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_A')")
@Validated
public class FakePgController {

    private final FakeCheckoutService checkoutService;

    public FakePgController(FakeCheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PostMapping("/checkout")
    public Map<String, Object> checkout(@RequestBody @Validated CheckoutRequest req) {
        return checkoutService.checkout(req.paymentKey(), req.amount(), req.simulate(),
                req.installmentMonths() == null ? 0 : req.installmentMonths());
    }

    @PostMapping("/issue-billing-key")
    public Map<String, Object> issueBillingKey(@RequestBody @Validated IssueBillingKeyRequest req) {
        return checkoutService.issueBillingKey(req.cardLabel(), req.simulate());
    }
}
