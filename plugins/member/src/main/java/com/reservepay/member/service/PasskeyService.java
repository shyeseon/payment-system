package com.reservepay.member.service;

import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.member.dto.PasskeyConfirmRequest;
import com.reservepay.member.dto.PasskeyRegisterRequest;
import com.reservepay.member.mapper.MemberMapper;
import com.reservepay.member.mapper.PasskeyMapper;
import com.reservepay.member.model.Member;
import com.reservepay.member.model.MemberErrors;
import com.reservepay.member.model.Passkey;
import com.reservepay.member.model.PasskeyChallenge;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 패스키 결제 인증 — 명세 13.5. 로그인에는 쓰지 않는다.
 * 확인에 성공하면 결제 비밀번호와 똑같은 일회용 확인 토큰을 발급하므로 결제 쪽은 인증 수단을 구분하지 않는다.
 * 일회용 값을 소비한 뒤 검증에 실패해도 되살아나지 않도록 트랜잭션으로 묶지 않는다
 */
@Service
public class PasskeyService {

    private static final Logger log = LoggerFactory.getLogger(PasskeyService.class);
    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    private static final String REGISTER = "REGISTER";
    private static final String PAYMENT = "PAYMENT";

    private final PasskeyMapper passkeyMapper;
    private final MemberMapper memberMapper;
    private final PayAuthService payAuthService;
    private final PasskeyVerifier verifier;
    private final String rpId;

    public PasskeyService(PasskeyMapper passkeyMapper, MemberMapper memberMapper, PayAuthService payAuthService,
                          @Value("${WEBAUTHN_RP_ID:localhost}") String rpId,
                          @Value("${WEBAUTHN_ORIGINS:http://localhost:8080}") Set<String> origins) {
        this.passkeyMapper = passkeyMapper;
        this.memberMapper = memberMapper;
        this.payAuthService = payAuthService;
        this.verifier = new PasskeyVerifier(rpId, origins);
        this.rpId = rpId;
    }

    /** navigator.credentials.create()에 넘길 값. 결제 비밀번호를 먼저 확인한다 */
    public Map<String, Object> registrationOptions(Long memberId, String payPassword) {
        payAuthService.checkPassword(memberId, payPassword);
        Member member = memberMapper.findById(memberId);
        return Map.of(
                "challenge", newChallenge(memberId, REGISTER, null, null, null),
                "rp", Map.of("id", rpId, "name", "reservepay"),
                // 기기에 저장되는 값이라 회원 ID 대신 유추할 수 없는 식별 키를 쓴다
                "user", Map.of("id", base64(memberMapper.findCustomerKey(memberId).getBytes(StandardCharsets.UTF_8)),
                        "name", member.email(), "displayName", member.name()),
                "pubKeyCredParams", List.of(Map.of("type", "public-key", "alg", PasskeyVerifier.ES256),
                        Map.of("type", "public-key", "alg", PasskeyVerifier.RS256)),
                "authenticatorSelection", Map.of("userVerification", "required"),
                "excludeCredentials", descriptors(passkeyMapper.findByMember(memberId)),
                "attestation", "none",
                "timeout", CHALLENGE_TTL.toMillis());
    }

    public Passkey register(Long memberId, PasskeyRegisterRequest req) {
        try {
            consume(memberId, REGISTER, req.clientDataJson());
            long signCount = verifier.verifyRegistration(req.credentialId(), req.clientDataJson(),
                    req.authenticatorData(), req.publicKey(), req.algorithm());
            Long id = passkeyMapper.insert(memberId, req.credentialId(), req.publicKey(), req.algorithm(), signCount,
                    req.label());
            return find(memberId, p -> p.id().equals(id));
        } catch (GeneralSecurityException | DuplicateKeyException e) {
            throw rejected(memberId, e);
        }
    }

    public List<Passkey> findByMember(Long memberId) {
        return passkeyMapper.findByMember(memberId);
    }

    public void delete(Long memberId, Long id) {
        if (passkeyMapper.delete(id, memberId) == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
    }

    /** navigator.credentials.get()에 넘길 값. 일회용 값을 결제 대상과 금액에 묶는다 */
    public Map<String, Object> paymentOptions(Long memberId, String targetType, Long targetId, long amount) {
        List<Passkey> passkeys = passkeyMapper.findByMember(memberId);
        if (passkeys.isEmpty()) {
            throw new ApiException(MemberErrors.MEM_1007);
        }
        return Map.of(
                "challenge", newChallenge(memberId, PAYMENT, targetType, targetId, amount),
                "rpId", rpId,
                "allowCredentials", descriptors(passkeys),
                "userVerification", "required",
                "timeout", CHALLENGE_TTL.toMillis());
    }

    /** 대상과 금액은 요청이 아니라 발급할 때 묶어 둔 값을 쓴다 */
    public String confirm(Long memberId, PasskeyConfirmRequest req) {
        try {
            PasskeyChallenge challenge = consume(memberId, PAYMENT, req.clientDataJson());
            Passkey passkey = find(memberId, p -> p.credentialId().equals(req.credentialId()));
            long signCount = verifier.verifyAssertion(req.clientDataJson(), req.authenticatorData(), req.signature(),
                    passkey.publicKey(), passkey.algorithm());
            if (passkeyMapper.recordUse(passkey.id(), signCount) == 0) {
                throw new GeneralSecurityException("서명 횟수가 늘지 않음. 복제된 인증기일 수 있음");
            }
            return payAuthService.issueToken(memberId, challenge.targetType(), challenge.targetId(),
                    challenge.amount(), "PASSKEY");
        } catch (GeneralSecurityException e) {
            throw rejected(memberId, e);
        }
    }

    @Scheduled(cron = "0 45 4 * * *", zone = "Asia/Seoul")
    public void cleanupExpiredChallenges() {
        passkeyMapper.deleteExpiredChallenges();
    }

    private String newChallenge(Long memberId, String purpose, String targetType, Long targetId, Long amount) {
        String challenge = payAuthService.randomToken();
        passkeyMapper.insertChallenge(memberId, purpose, targetType, targetId, amount, AuthService.hash(challenge),
                Instant.now().plus(CHALLENGE_TTL));
        return challenge;
    }

    private PasskeyChallenge consume(Long memberId, String purpose, String clientDataJson)
            throws GeneralSecurityException {
        PasskeyChallenge challenge = passkeyMapper.consumeChallenge(
                AuthService.hash(PasskeyVerifier.challengeOf(clientDataJson)), memberId, purpose);
        if (challenge == null) {
            throw new GeneralSecurityException("발급하지 않았거나 이미 썼거나 만료된 일회용 값");
        }
        return challenge;
    }

    private Passkey find(Long memberId, Predicate<Passkey> condition)
            throws GeneralSecurityException {
        return passkeyMapper.findByMember(memberId).stream().filter(condition).findFirst()
                .orElseThrow(() -> new GeneralSecurityException("등록되지 않은 패스키"));
    }

    private static List<Map<String, String>> descriptors(List<Passkey> passkeys) {
        return passkeys.stream().map(p -> Map.of("type", "public-key", "id", p.credentialId())).toList();
    }

    /** 이유는 로그에만 남기고 화면에는 구분하지 않는다 */
    private static ApiException rejected(Long memberId, Exception e) {
        log.warn("passkey rejected memberId={} reason={}", memberId, e.getMessage());
        return new ApiException(MemberErrors.MEM_1006);
    }

    private static String base64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
