package com.reservepay.payment;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * PG 웹훅 수신. 30초 안에 응답해야 하므로 저장만 하고 바로 응답 — 설계서 11.1.
 * shortcut: 포트원 서명 검증(공식 SDK 검증 함수) 미구현, 실제 포트원 채널 연동 시 검증 후 저장으로 교체
 */
@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/portone")
    public ResponseEntity<Void> receive(@RequestHeader(value = "webhook-id", required = false) String messageId,
                                        @RequestBody Map<String, Object> body) {
        String paymentKey = body.get("paymentKey") instanceof String s ? s : null;
        String type = body.get("type") instanceof String s ? s : "unknown";
        String id = messageId != null ? messageId : "noid-" + paymentKey + "-" + type;
        webhookService.store(id, paymentKey, type, toJson(body));
        return ResponseEntity.status(HttpStatus.OK).build();
    }

    private String toJson(Map<String, Object> body) {
        try {
            return new tools.jackson.databind.ObjectMapper().writeValueAsString(body);
        } catch (Exception e) {
            return "{}";
        }
    }
}
