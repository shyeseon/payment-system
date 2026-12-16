package com.reservepay.pgtoss.service;

import com.reservepay.contracts.event.PgWebhookReceived;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 서명을 확인한 웹훅만 결제 플러그인에 알린다 */
@Service
public class TossWebhookService {

    private static final int PAYMENT_KEY_LENGTH = 32; // 우리 결제 ID 길이 (6.6)

    private final TossWebhookVerifier verifier;
    private final ApplicationEventPublisher events;
    private final ObjectMapper mapper = new ObjectMapper();

    public TossWebhookService(TossWebhookVerifier verifier, ApplicationEventPublisher events) {
        this.verifier = verifier;
        this.events = events;
    }

    /** 서명이 맞지 않으면 false */
    public boolean receive(byte[] body, String transmissionTime, String signature) {
        if (!verifier.verify(body, transmissionTime, signature)) {
            return false;
        }
        JsonNode json = mapper.readTree(body);
        String orderId = json.path("data").path("orderId").asString("");
        // 전송 ID는 재전송마다 바뀌므로 중복 판정에 쓰지 않는다 (토스 문서). eventId가 없으면 본문 해시로 판정
        String messageId = json.path("eventId").asString("");
        events.publishEvent(new PgWebhookReceived(messageId.isEmpty() ? sha256(body) : messageId,
                orderId.length() == PAYMENT_KEY_LENGTH ? orderId : null,
                json.path("eventType").asString("unknown"), new String(body, StandardCharsets.UTF_8)));
        return true;
    }

    private static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
