package com.reservepay.pgtoss.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class TossWebhookVerifierTest {

    private static final String KEY = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";
    private static final String TIME = "2026-12-16T12:00:00+09:00";
    private static final byte[] BODY = "{\"eventType\":\"PAYMENT_STATUS_CHANGED\"}".getBytes(StandardCharsets.UTF_8);

    @Test
    void 올바른_서명은_통과한다() {
        assertTrue(verifierAt("2026-12-16T03:01:00Z").verify(BODY, TIME, "v1:AAAA," + sign(BODY)));
    }

    @Test
    void 본문이_바뀌면_거절한다() {
        assertFalse(verifierAt("2026-12-16T03:01:00Z").verify("{}".getBytes(), TIME, sign(BODY)));
    }

    @Test
    void 발송_시각이_5분_넘게_차이_나면_거절한다() {
        assertFalse(verifierAt("2026-12-16T03:06:00Z").verify(BODY, TIME, sign(BODY)));
    }

    @Test
    void 보안_키가_없거나_서명이_없거나_형식이_깨지면_거절한다() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-16T03:01:00Z"), ZoneOffset.UTC);
        assertFalse(new TossWebhookVerifier("", clock).verify(BODY, TIME, sign(BODY)));
        assertFalse(verifierAt("2026-12-16T03:01:00Z").verify(BODY, TIME, null));
        assertFalse(verifierAt("2026-12-16T03:01:00Z").verify(BODY, TIME, "v1:***"));
        assertFalse(verifierAt("2026-12-16T03:01:00Z").verify(BODY, "어제", sign(BODY)));
    }

    private static TossWebhookVerifier verifierAt(String now) {
        return new TossWebhookVerifier(KEY, Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
    }

    private static String sign(byte[] body) {
        return "v1:" + Base64.getEncoder().encodeToString(
                TossWebhookVerifier.hmac(KEY.getBytes(StandardCharsets.UTF_8), body, TIME));
    }
}
