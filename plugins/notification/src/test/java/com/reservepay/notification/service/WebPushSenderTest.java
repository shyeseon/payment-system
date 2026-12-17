package com.reservepay.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.reservepay.notification.model.PushSubscription;
import com.reservepay.notification.service.PushSender.Result;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class WebPushSenderTest {

    // RFC 8291 부록 A의 예제 값
    private static final String SERVER_PUBLIC =
            "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String SERVER_PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";
    private static final String USER_PUBLIC =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final String SUBSCRIPTION =
            "{\"keys\":{\"p256dh\":\"" + USER_PUBLIC + "\",\"auth\":\"" + AUTH + "\"}}";

    @Test
    void 표준_문서의_예제와_같은_암호문을_만든다() throws Exception {
        KeyPair serverKeys = new KeyPair(WebPushCrypto.decodePublicKey(decode(SERVER_PUBLIC)),
                WebPushCrypto.decodePrivateKey(decode(SERVER_PRIVATE)));
        byte[] body = WebPushCrypto.encrypt("When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8),
                decode(USER_PUBLIC), decode(AUTH), serverKeys, decode("DGv6ra1nlYgDCS1FRnbzlw"));
        assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6T"
                + "lzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
                WebPushCrypto.base64(body));
    }

    @Test
    void 푸시_서비스의_응답에_따라_결과가_갈린다() throws Exception {
        assertEquals(Result.DELIVERED, sendTo(201, null));
        assertEquals(Result.GONE, sendTo(410, null));
        assertEquals(Result.RETRY, sendTo(503, null));
        assertEquals(Result.RETRY, sendTo(429, null));
        assertEquals(Result.REJECTED, sendTo(403, null));
    }

    @Test
    void 서버_서명과_만료_시간을_함께_보낸다() throws Exception {
        AtomicReference<Headers> headers = new AtomicReference<>();
        sendTo(201, headers);
        assertEquals("aes128gcm", headers.get().getFirst("Content-Encoding"));
        assertEquals("300", headers.get().getFirst("TTL"));
        String authorization = headers.get().getFirst("Authorization");
        assertTrue(authorization.endsWith(", k=" + SERVER_PUBLIC));
        String[] jwt = authorization.substring("vapid t=".length(), authorization.indexOf(',')).split("\\.");
        Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
        verifier.initVerify(WebPushCrypto.decodePublicKey(decode(SERVER_PUBLIC)));
        verifier.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(decode(jwt[2])));
        assertTrue(new String(decode(jwt[1]), StandardCharsets.UTF_8).contains("\"aud\":\"http://127.0.0.1:"));
    }

    @Test
    void 알려진_푸시_서비스_주소만_받는다() {
        assertTrue(WebPushSender.isPushService(URI.create("https://fcm.googleapis.com/fcm/send/abc")));
        assertTrue(WebPushSender.isPushService(URI.create("https://updates.push.services.mozilla.com/wpush/v2/x")));
        assertTrue(WebPushSender.isPushService(URI.create("https://web.push.apple.com/x")));
        for (String bad : new String[]{"http://fcm.googleapis.com/x", "https://169.254.169.254/latest",
                "https://fcm.googleapis.com.evil.io/x", "https://evilfcm.googleapis.com.io/x",
                "https://fcm.googleapis.com@127.0.0.1/x", "https://fcm.googleapis.com:8443/x", "seed-endpoint-2"}) {
            assertFalse(WebPushSender.isPushService(URI.create(bad)), bad);
        }
    }

    @Test
    void 짝이_아닌_키로는_기동하지_않는다() {
        assertThrows(IllegalStateException.class,
                () -> new WebPushSender(USER_PUBLIC, SERVER_PRIVATE, "mailto:test@example.com"));
    }

    private static Result sendTo(int status, AtomicReference<Headers> headers) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            if (headers != null) {
                headers.set(exchange.getRequestHeaders());
            }
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/push";
            WebPushSender sender = new WebPushSender(SERVER_PUBLIC, SERVER_PRIVATE, "mailto:test@example.com", uri -> true);
            return sender.send(new PushSubscription(1L, 2L, endpoint, SUBSCRIPTION, null), "결제 요청", "30,000원", "/#a");
        } finally {
            server.stop(0);
        }
    }

    private static byte[] decode(String base64) {
        return Base64.getUrlDecoder().decode(base64);
    }
}
