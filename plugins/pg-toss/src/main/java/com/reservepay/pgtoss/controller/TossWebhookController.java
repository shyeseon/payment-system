package com.reservepay.pgtoss.controller;

import com.reservepay.pgtoss.service.TossWebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 토스페이먼츠 웹훅 수신. 10초 안에 응답해야 하므로 서명 검증과 저장만 하고 바로 응답 — 명세 6.8, 11.1 */
@RestController
@RequestMapping("/api/v1/webhooks/toss")
public class TossWebhookController {

    private static final Logger log = LoggerFactory.getLogger(TossWebhookController.class);

    private final TossWebhookService webhookService;

    public TossWebhookController(TossWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping
    public ResponseEntity<Void> receive(
            @RequestHeader(value = "tosspayments-webhook-transmission-time", required = false) String transmissionTime,
            @RequestHeader(value = "tosspayments-webhook-signature", required = false) String signature,
            @RequestBody byte[] body) {
        if (!webhookService.receive(body, transmissionTime, signature)) {
            log.warn("toss webhook rejected: invalid signature");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok().build();
    }
}
