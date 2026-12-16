package com.reservepay.fakepg;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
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

    private final FakePgMapper fakePgMapper;

    public FakePgController(FakePgMapper fakePgMapper) {
        this.fakePgMapper = fakePgMapper;
    }

    public record CheckoutRequest(@NotBlank String paymentKey, @NotNull Long amount, String simulate) {}

    @PostMapping("/checkout")
    public Map<String, Object> checkout(@RequestBody @Validated CheckoutRequest req) {
        if ("FAIL".equals(req.simulate())) {
            return Map.of("status", "FAILED", "message", "카드사 거절 (시뮬레이션)");
        }
        String pgTxId = FakePgClient.newTxId();
        fakePgMapper.authenticate(FakePgClient.CHANNEL, pgTxId, req.paymentKey(), req.amount());
        return Map.of("status", "IN_PROGRESS", "pgTxId", pgTxId);
    }

    public record IssueBillingKeyRequest(@NotBlank String cardLabel, String simulate) {}

    /**
     * 빌링키 발급 "결제창" 흉내 — 설계서 5.2. 카드정보는 PG(여기)에서 끝나고
     * 우리 서버는 돌려받은 빌링키만 등록한다. simulate=DECLINE이면 청구가 항상 거절되는 카드
     */
    @PostMapping("/issue-billing-key")
    public Map<String, Object> issueBillingKey(@RequestBody @Validated IssueBillingKeyRequest req) {
        String billingKey = "FAKEBK" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        fakePgMapper.insertBillingKey(billingKey, req.cardLabel(), "DECLINE".equals(req.simulate()));
        return Map.of("status", "ISSUED", "billingKey", billingKey, "cardLabel", req.cardLabel());
    }
}
