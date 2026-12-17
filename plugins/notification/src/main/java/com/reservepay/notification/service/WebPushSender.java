package com.reservepay.notification.service;

import com.reservepay.notification.model.PushSubscription;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 브라우저 회사의 푸시 서비스로 실제 웹 푸시를 보낸다 — 명세 5.5 */
public class WebPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(WebPushSender.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 구독 주소는 클라이언트가 보낸 값이다. 아무 주소나 받으면 우리 서버가 내부망을 찌르는 데 쓰일 수 있다 */
    private static final List<String> PUSH_SERVICES = List.of(
            "fcm.googleapis.com", "push.services.mozilla.com", "notify.windows.com", "push.apple.com");
    private static final Duration JWT_TTL = Duration.ofHours(12); // 최대 24시간 (RFC 8292)
    private static final int TTL_SECONDS = 86_400;
    private static final int ACTION_TTL_SECONDS = 300; // 눌러서 처리하는 알림은 승인 만료(5분) 뒤에 도착하면 소용없다
    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final String publicKey;
    private final ECPrivateKey privateKey;
    private final String subject;
    private final Predicate<URI> allowedEndpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public WebPushSender(String publicKey, String privateKey, String subject) {
        this(publicKey, privateKey, subject, WebPushSender::isPushService);
    }

    WebPushSender(String publicKey, String privateKey, String subject, Predicate<URI> allowedEndpoint) {
        if (!subject.startsWith("mailto:") && !subject.startsWith("https://")) {
            throw new IllegalStateException("VAPID_SUBJECT는 mailto: 또는 https:// 로 시작하는 연락처여야 함");
        }
        try {
            this.privateKey = WebPushCrypto.decodePrivateKey(decode(privateKey));
            // 짝이 맞지 않는 키는 발송할 때마다 거절되므로 기동할 때 확인한다
            byte[] probe = WebPushCrypto.encodePoint(WebPushCrypto.decodePublicKey(decode(publicKey)));
            if (!matches(this.privateKey, probe)) {
                throw new GeneralSecurityException("공개 키와 개인 키가 짝이 아님");
            }
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("VAPID 키가 올바르지 않음. scripts/VapidKeys.java로 만든 값을 넣으세요", e);
        }
        this.publicKey = publicKey;
        this.subject = subject;
        this.allowedEndpoint = allowedEndpoint;
    }

    @Override
    public String publicKey() {
        return publicKey;
    }

    @Override
    public boolean accepts(String endpoint, String subscriptionJson) {
        try {
            return allowedEndpoint.test(URI.create(endpoint)) && Keys.parse(subscriptionJson) != null;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public Result send(PushSubscription subscription, String title, String body, String link) {
        if (!accepts(subscription.endpoint(), subscription.subJson())) {
            return Result.GONE; // 키가 없던 때 저장한 데모 구독 등
        }
        try {
            URI endpoint = URI.create(subscription.endpoint());
            Keys keys = Keys.parse(subscription.subJson());
            Map<String, Object> message = new HashMap<>();
            message.put("title", title);
            message.put("body", body);
            message.put("link", link);
            byte[] encrypted = WebPushCrypto.encrypt(MAPPER.writeValueAsBytes(message), keys.p256dh(), keys.auth());
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(TIMEOUT)
                    .header("Content-Type", "application/octet-stream")
                    .header("Content-Encoding", "aes128gcm")
                    .header("TTL", String.valueOf(link == null ? TTL_SECONDS : ACTION_TTL_SECONDS))
                    .header("Urgency", link == null ? "normal" : "high")
                    .header("Authorization", "vapid t=" + jwt(endpoint) + ", k=" + publicKey)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(encrypted)).build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            return toResult(response.statusCode(), response.body());
        } catch (IOException e) {
            log.warn("push service unreachable subscriptionId={} {}", subscription.id(), e.toString());
            return Result.RETRY;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.RETRY;
        } catch (GeneralSecurityException e) {
            log.error("push encryption failed subscriptionId={}", subscription.id(), e);
            return Result.REJECTED;
        }
    }

    private static Result toResult(int status, String body) {
        if (status >= 200 && status < 300) {
            return Result.DELIVERED;
        }
        if (status == 404 || status == 410) {
            return Result.GONE;
        }
        log.warn("push rejected status={} body={}", status, body.substring(0, Math.min(200, body.length())));
        return status == 429 || status >= 500 ? Result.RETRY : Result.REJECTED;
    }

    private String jwt(URI endpoint) throws GeneralSecurityException {
        return WebPushCrypto.signJwt(MAPPER.writeValueAsString(Map.of(
                "aud", endpoint.getScheme() + "://" + endpoint.getRawAuthority(),
                "exp", Instant.now().plus(JWT_TTL).getEpochSecond(), "sub", subject)), privateKey);
    }

    static boolean isPushService(URI endpoint) {
        String host = endpoint.getHost();
        return "https".equals(endpoint.getScheme()) && host != null && endpoint.getUserInfo() == null
                && endpoint.getPort() == -1
                && PUSH_SERVICES.stream().anyMatch(allowed -> host.equals(allowed) || host.endsWith("." + allowed));
    }

    private static boolean matches(ECPrivateKey privateKey, byte[] publicKey) throws GeneralSecurityException {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(publicKey);
        byte[] signature = signer.sign();
        signer.initVerify(WebPushCrypto.decodePublicKey(publicKey));
        signer.update(publicKey);
        return signer.verify(signature);
    }

    private static byte[] decode(String base64) {
        return Base64.getUrlDecoder().decode(base64.replaceAll("=+$", ""));
    }

    /** 브라우저가 만든 구독의 암호화 키 */
    private record Keys(byte[] p256dh, byte[] auth) {

        static Keys parse(String subscriptionJson) throws GeneralSecurityException {
            JsonNode keys = MAPPER.readTree(subscriptionJson).path("keys");
            byte[] p256dh = decode(keys.path("p256dh").asString(""));
            byte[] auth = decode(keys.path("auth").asString(""));
            WebPushCrypto.decodePublicKey(p256dh);
            if (auth.length != 16) {
                throw new GeneralSecurityException("auth 길이가 16바이트가 아님");
            }
            return new Keys(p256dh, auth);
        }
    }
}
