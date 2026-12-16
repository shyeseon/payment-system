package com.reservepay.pgtoss.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 토스 웹훅 서명 검증: HMAC-SHA256("{본문}:{발송 시각}", 보안 키).
 * 보안 키가 설정되지 않으면 모든 웹훅을 거절한다. 재조회가 주 경로라 웹훅 없이도 결제는 수렴한다 (4.5)
 */
@Component
public class TossWebhookVerifier {

    private static final Duration MAX_SKEW = Duration.ofMinutes(5); // 재생 공격 방지 (토스 권장)

    private final String securityKey;
    private final Clock clock;

    @Autowired
    public TossWebhookVerifier(@Value("${TOSS_SECURITY_KEY:}") String securityKey) {
        this(securityKey, Clock.systemUTC());
    }

    TossWebhookVerifier(String securityKey, Clock clock) {
        this.securityKey = securityKey.trim();
        this.clock = clock;
    }

    public boolean verify(byte[] body, String transmissionTime, String signatureHeader) {
        if (securityKey.isEmpty() || transmissionTime == null || signatureHeader == null) {
            return false;
        }
        try {
            Duration skew = Duration.between(OffsetDateTime.parse(transmissionTime).toInstant(), clock.instant()).abs();
            if (skew.compareTo(MAX_SKEW) > 0) {
                return false;
            }
        } catch (DateTimeException e) {
            return false;
        }
        for (byte[] key : candidateKeys()) {
            byte[] expected = hmac(key, body, transmissionTime);
            for (String part : signatureHeader.split(",")) { // 키 교체 중에는 서명이 2개 이상 온다
                String sig = part.trim();
                if (sig.startsWith("v1:") && matches(expected, sig.substring(3))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 토스 문서가 보안 키(64자 hex)를 문자열로 쓰는지 바이트로 변환해 쓰는지 명시하지 않아 둘 다 허용한다 */
    private List<byte[]> candidateKeys() {
        List<byte[]> keys = new ArrayList<>();
        keys.add(securityKey.getBytes(StandardCharsets.UTF_8));
        if (securityKey.matches("([0-9a-fA-F]{2})+")) {
            keys.add(HexFormat.of().parseHex(securityKey));
        }
        return keys;
    }

    private static boolean matches(byte[] expected, String base64) {
        try {
            return MessageDigest.isEqual(expected, Base64.getDecoder().decode(base64));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static byte[] hmac(byte[] key, byte[] body, String transmissionTime) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            mac.update(body);
            mac.update((":" + transmissionTime).getBytes(StandardCharsets.UTF_8));
            return mac.doFinal();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
