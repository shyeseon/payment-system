package com.reservepay.member.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PasskeyVerifierTest {

    private static final String ORIGIN = "http://localhost:8080";
    private static final int VERIFIED = 0x05;
    private static final int ATTESTED = 0x45;
    private static final byte[] CREDENTIAL_ID = {1, 2, 3, 4};

    private static KeyPair ec;
    private static KeyPair rsa;

    private final PasskeyVerifier verifier = new PasskeyVerifier("localhost", Set.of(ORIGIN));

    @BeforeAll
    static void createKeys() throws Exception {
        KeyPairGenerator ecGenerator = KeyPairGenerator.getInstance("EC");
        ecGenerator.initialize(new ECGenParameterSpec("secp256r1"));
        ec = ecGenerator.generateKeyPair();
        KeyPairGenerator rsaGenerator = KeyPairGenerator.getInstance("RSA");
        rsaGenerator.initialize(2048);
        rsa = rsaGenerator.generateKeyPair();
    }

    @Test
    void 올바른_서명을_두_방식_모두_통과시킨다() throws Exception {
        assertEquals(7, assertion(ec, "SHA256withECDSA", PasskeyVerifier.ES256, "webauthn.get", ORIGIN, "localhost", VERIFIED));
        assertEquals(7, assertion(rsa, "SHA256withRSA", PasskeyVerifier.RS256, "webauthn.get", ORIGIN, "localhost", VERIFIED));
    }

    @Test
    void 출처_도메인_용도가_다르거나_본인_확인이_없으면_거절한다() {
        rejects("webauthn.get", "https://evil.example", "localhost", VERIFIED);
        rejects("webauthn.get", ORIGIN, "evil.example", VERIFIED);
        rejects("webauthn.create", ORIGIN, "localhost", VERIFIED);
        rejects("webauthn.get", ORIGIN, "localhost", 0x01); // 누르기만 하고 생체·잠금 확인을 안 함
    }

    @Test
    void 내용을_바꾸거나_다른_키로_서명하면_거절한다() throws Exception {
        byte[] client = clientData("webauthn.get", ORIGIN);
        byte[] data = authenticatorData("localhost", VERIFIED);
        String signature = encode(sign(ec, "SHA256withECDSA", data, client));
        String tampered = encode(new String(client, StandardCharsets.UTF_8).replace("abc", "abd").getBytes(StandardCharsets.UTF_8));
        assertThrows(GeneralSecurityException.class, () -> verifier.verifyAssertion(tampered, encode(data), signature,
                encode(ec.getPublic().getEncoded()), PasskeyVerifier.ES256));
        assertThrows(GeneralSecurityException.class, () -> verifier.verifyAssertion(encode(client), encode(data),
                "AAAA", encode(ec.getPublic().getEncoded()), PasskeyVerifier.ES256));
    }

    @Test
    void 등록할_때_패스키_ID와_키를_확인한다() throws Exception {
        String client = encode(clientData("webauthn.create", ORIGIN));
        String data = encode(authenticatorData("localhost", ATTESTED));
        String key = encode(ec.getPublic().getEncoded());
        assertEquals(7, verifier.verifyRegistration(encode(CREDENTIAL_ID), client, data, key, PasskeyVerifier.ES256));
        assertThrows(GeneralSecurityException.class,
                () -> verifier.verifyRegistration(encode(new byte[]{9}), client, data, key, PasskeyVerifier.ES256));
        assertThrows(GeneralSecurityException.class, // 키 종류가 서명 방식과 다름
                () -> verifier.verifyRegistration(encode(CREDENTIAL_ID), client, data, key, PasskeyVerifier.RS256));
        assertThrows(GeneralSecurityException.class,
                () -> verifier.verifyRegistration(encode(CREDENTIAL_ID), client, data, key, -8));
    }

    private void rejects(String type, String origin, String rpId, int flags) {
        assertThrows(GeneralSecurityException.class,
                () -> assertion(ec, "SHA256withECDSA", PasskeyVerifier.ES256, type, origin, rpId, flags));
    }

    private long assertion(KeyPair keys, String signatureName, int algorithm, String type, String origin, String rpId,
                           int flags) throws Exception {
        byte[] client = clientData(type, origin);
        byte[] data = authenticatorData(rpId, flags);
        return verifier.verifyAssertion(encode(client), encode(data), encode(sign(keys, signatureName, data, client)),
                encode(keys.getPublic().getEncoded()), algorithm);
    }

    private static byte[] clientData(String type, String origin) {
        return ("{\"type\":\"" + type + "\",\"challenge\":\"abc\",\"origin\":\"" + origin + "\",\"crossOrigin\":false}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] authenticatorData(String rpId, int flags) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(MessageDigest.getInstance("SHA-256").digest(rpId.getBytes(StandardCharsets.UTF_8)));
        out.write(flags);
        out.writeBytes(ByteBuffer.allocate(4).putInt(7).array());
        if (flags == ATTESTED) {
            out.writeBytes(new byte[16]);
            out.writeBytes(new byte[]{0, (byte) CREDENTIAL_ID.length});
            out.writeBytes(CREDENTIAL_ID);
        }
        return out.toByteArray();
    }

    private static byte[] sign(KeyPair keys, String name, byte[] data, byte[] client) throws Exception {
        Signature signature = Signature.getInstance(name);
        signature.initSign(keys.getPrivate());
        signature.update(data);
        signature.update(MessageDigest.getInstance("SHA-256").digest(client));
        return signature.sign();
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
