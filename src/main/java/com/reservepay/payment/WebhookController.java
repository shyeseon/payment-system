package com.reservepay.payment;

import com.reservepay.toss.TossWebhookVerifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 토스페이먼츠 웹훅 수신. 10초 안에 응답해야 하므로 서명 검증과 저장만 하고 바로 응답 — 설계서 6.8, 11.1 */
@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

    private static final Logger log = LoggerFactory.getLogger(WebhookController.class);
    private static final int PAYMENT_KEY_LENGTH = 32; // 우리 결제 ID 길이 (6.6)

    private final WebhookService webhookService;
    private final TossWebhookVerifier verifier;
    private final ObjectMapper mapper = new ObjectMapper();

    public WebhookController(WebhookService webhookService, TossWebhookVerifier verifier) {
        this.webhookService = webhookService;
        this.verifier = verifier;
    }

    @PostMapping("/toss")
    public ResponseEntity<Void> receive(
            @RequestHeader(value = "tosspayments-webhook-transmission-time", required = false) String transmissionTime,
            @RequestHeader(value = "tosspayments-webhook-signature", required = false) String signature,
            @RequestBody byte[] body) {
        if (!verifier.verify(body, transmissionTime, signature)) {
            log.warn("toss webhook rejected: invalid signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        JsonNode json = mapper.readTree(body);
        String orderId = json.path("data").path("orderId").asString("");
        // 전송 ID는 재전송마다 바뀌므로 중복 판정에 쓰지 않는다 (토스 문서). eventId가 없으면 본문 해시로 판정
        String messageId = json.path("eventId").asString("");
        webhookService.store(messageId.isEmpty() ? sha256(body) : messageId,
                orderId.length() == PAYMENT_KEY_LENGTH ? orderId : null,
                json.path("eventType").asString("unknown"), new String(body, StandardCharsets.UTF_8));
        return ResponseEntity.ok().build();
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
