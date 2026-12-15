package com.reservepay.fakepg;

import com.reservepay.common.Kst;
import com.reservepay.payment.WebhookService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가짜 PG의 "결제창". 고객이 결제창에서 승인하는 행위를 흉내 낸다.
 * 외부 시스템 흉내이므로 우리 서비스의 인증·권한을 적용하지 않는다.
 */
@RestController
@RequestMapping("/fakepg")
@Validated
public class FakePgController {

    private final FakePgMapper fakePgMapper;
    private final WebhookService webhookService;

    public FakePgController(FakePgMapper fakePgMapper, WebhookService webhookService) {
        this.fakePgMapper = fakePgMapper;
        this.webhookService = webhookService;
    }

    public record CheckoutRequest(@NotBlank String paymentKey, @NotNull Long amount, String simulate) {}

    @PostMapping("/checkout")
    @Transactional
    public Map<String, Object> checkout(@RequestBody @Validated CheckoutRequest req) {
        if ("FAIL".equals(req.simulate())) {
            return Map.of("status", "FAILED", "message", "카드사 거절 (시뮬레이션)");
        }
        String pgTxId = "FAKEA" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        fakePgMapper.approve(FakePgClient.CHANNEL, pgTxId, req.paymentKey(), req.amount());
        // 매입 기준일: 승인 당일로 단순화. shortcut: 실제 PG는 승인 다음 영업일 매입, 실 PG 연동 시 분리
        fakePgMapper.insertSettlementRecord(FakePgClient.CHANNEL, "PAYMENT", pgTxId, req.paymentKey(),
                req.amount(), Kst.today());
        // 웹훅 흉내: HTTP 왕복 대신 수신 테이블에 직접 적재. shortcut: 실제 포트원 웹훅은 서명 검증 필요
        if (!"NO_WEBHOOK".equals(req.simulate())) {
            webhookService.store("fake-evt-" + pgTxId, req.paymentKey(), "Transaction.Paid",
                    "{\"paymentKey\":\"" + req.paymentKey() + "\"}");
        }
        return Map.of("status", "APPROVED", "pgTxId", pgTxId);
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
