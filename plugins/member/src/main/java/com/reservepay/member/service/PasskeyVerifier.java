package com.reservepay.member.service;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 브라우저가 만든 패스키 응답을 WebAuthn 규칙대로 검증한다. 어긋나면 모두 GeneralSecurityException.
 * 인증기 제조사는 확인하지 않는다(attestation none). 그래서 공개 키도 브라우저가 풀어 준 값을 그대로 쓴다
 */
final class PasskeyVerifier {

    static final int ES256 = -7;
    static final int RS256 = -257; // Windows Hello
    private static final int RSA_MIN_BITS = 2048;

    private static final int FLAG_USER_PRESENT = 0x01;
    private static final int FLAG_USER_VERIFIED = 0x04;
    private static final int FLAG_ATTESTED = 0x40;
    private static final int HEADER_BYTES = 37; // 도메인 해시 32 | 플래그 1 | 서명 횟수 4
    private static final int AAGUID_BYTES = 16;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String rpId;
    private final Set<String> origins;

    PasskeyVerifier(String rpId, Set<String> origins) {
        this.rpId = rpId;
        this.origins = origins;
    }

    /** 응답에 담긴 일회용 값. 우리가 발급한 값인지는 부른 쪽이 확인한다 */
    static String challengeOf(String clientDataJson) throws GeneralSecurityException {
        return parse(decode(clientDataJson)).path("challenge").asString("");
    }

    /** 등록 응답 검증. 서명 횟수를 돌려준다 */
    long verifyRegistration(String credentialId, String clientDataJson, String authenticatorData, String publicKey,
                            int algorithm) throws GeneralSecurityException {
        verifyClientData(decode(clientDataJson), "webauthn.create");
        byte[] data = decode(authenticatorData);
        long signCount = verifyAuthenticatorData(data);
        if ((data[32] & FLAG_ATTESTED) == 0 || data.length < HEADER_BYTES + AAGUID_BYTES + 2) {
            throw new GeneralSecurityException("등록 정보가 없음");
        }
        int idStart = HEADER_BYTES + AAGUID_BYTES + 2;
        int idLength = ByteBuffer.wrap(data, idStart - 2, 2).getShort() & 0xFFFF;
        if (data.length < idStart + idLength
                || !Arrays.equals(Arrays.copyOfRange(data, idStart, idStart + idLength), decode(credentialId))) {
            throw new GeneralSecurityException("패스키 ID가 다름");
        }
        decodeKey(publicKey, algorithm);
        return signCount;
    }

    /** 결제 확인 응답 검증. 서명 횟수를 돌려준다 */
    long verifyAssertion(String clientDataJson, String authenticatorData, String signature, String publicKey,
                         int algorithm) throws GeneralSecurityException {
        byte[] clientData = decode(clientDataJson);
        verifyClientData(clientData, "webauthn.get");
        byte[] data = decode(authenticatorData);
        long signCount = verifyAuthenticatorData(data);
        Signature verifier = Signature.getInstance(algorithm == ES256 ? "SHA256withECDSA" : "SHA256withRSA");
        verifier.initVerify(decodeKey(publicKey, algorithm));
        verifier.update(data);
        verifier.update(sha256(clientData));
        if (!verifier.verify(decode(signature))) {
            throw new GeneralSecurityException("서명이 다름");
        }
        return signCount;
    }

    private void verifyClientData(byte[] clientData, String type) throws GeneralSecurityException {
        JsonNode json = parse(clientData);
        if (!type.equals(json.path("type").asString("")) || !origins.contains(json.path("origin").asString(""))
                || json.path("crossOrigin").asBoolean(false)) {
            throw new GeneralSecurityException("용도나 출처가 다름: " + json.path("type") + " " + json.path("origin"));
        }
    }

    private long verifyAuthenticatorData(byte[] data) throws GeneralSecurityException {
        if (data.length < HEADER_BYTES
                || !Arrays.equals(Arrays.copyOf(data, 32), sha256(rpId.getBytes(StandardCharsets.UTF_8)))) {
            throw new GeneralSecurityException("도메인이 다름");
        }
        int required = FLAG_USER_PRESENT | FLAG_USER_VERIFIED; // 생체나 기기 잠금으로 본인을 확인한 응답만 받는다
        if ((data[32] & required) != required) {
            throw new GeneralSecurityException("본인 확인을 하지 않음");
        }
        return ByteBuffer.wrap(data, 33, 4).getInt() & 0xFFFFFFFFL;
    }

    private static PublicKey decodeKey(String publicKey, int algorithm) throws GeneralSecurityException {
        X509EncodedKeySpec spec = new X509EncodedKeySpec(decode(publicKey));
        if (algorithm == ES256) {
            ECPublicKey key = (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(spec);
            AlgorithmParameters p256 = AlgorithmParameters.getInstance("EC");
            p256.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec expected = p256.getParameterSpec(ECParameterSpec.class);
            if (!key.getParams().getCurve().equals(expected.getCurve())) {
                throw new GeneralSecurityException("P-256 키가 아님");
            }
            return key;
        }
        if (algorithm == RS256) {
            RSAPublicKey key = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
            if (key.getModulus().bitLength() < RSA_MIN_BITS || key.getPublicExponent().equals(BigInteger.ONE)) {
                throw new GeneralSecurityException("RSA 키가 약함");
            }
            return key;
        }
        throw new GeneralSecurityException("지원하지 않는 서명 방식: " + algorithm);
    }

    private static JsonNode parse(byte[] json) throws GeneralSecurityException {
        try {
            return MAPPER.readTree(json);
        } catch (RuntimeException e) {
            throw new GeneralSecurityException("JSON이 아님", e);
        }
    }

    private static byte[] decode(String base64) throws GeneralSecurityException {
        try {
            return Base64.getUrlDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("base64url이 아님", e);
        }
    }

    private static byte[] sha256(byte[] data) throws GeneralSecurityException {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }
}
