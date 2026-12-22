package com.reservepay.member.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.security.AuthMember;
import com.reservepay.core.security.Authenticator;
import com.reservepay.member.mapper.MemberMapper;
import com.reservepay.member.model.Member;
import com.reservepay.member.model.MemberErrors;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 토큰은 불투명 랜덤 값을 해시로 DB 보관 (쿠키는 HttpOnly) — 명세 13.4.
 * 접근 토큰 15분, 갱신 토큰 14일. 갱신 토큰은 쓸 때마다 교체.
 */
@Service
public class AuthService implements Authenticator {

    public static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    public static final Duration REFRESH_TTL = Duration.ofDays(14);
    private static final int LOGIN_FAILURE_LIMIT = 5;                         // 로그인 시도: 계정당 5분에 5회 (17.3)
    private static final Duration LOGIN_FAILURE_WINDOW = Duration.ofMinutes(5);

    private final MemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;
    private final OperationLog operationLog;
    private final SecureRandom random = new SecureRandom();

    public AuthService(MemberMapper memberMapper, PasswordEncoder passwordEncoder, OperationLog operationLog) {
        this.memberMapper = memberMapper;
        this.passwordEncoder = passwordEncoder;
        this.operationLog = operationLog;
    }

    public record TokenPair(String accessToken, String refreshToken) {}

    public record Login(Member member, TokenPair tokens) {}

    /** 트랜잭션을 걸지 않는다. 비밀번호 해시 계산(약 0.1초) 동안 DB 커넥션을 붙잡지 않기 위함 */
    public Long signup(String email, String rawPassword, String name, String role) {
        String passwordHash = passwordEncoder.encode(rawPassword);
        try {
            return memberMapper.insert(email, passwordHash, name, role);
        } catch (DuplicateKeyException e) {
            throw new ApiException(MemberErrors.MEM_1001);
        }
    }

    /**
     * 틀린 시도가 5분 안에 5번 쌓이면 맞는 비밀번호도 받지 않는다. 없는 계정도 같은 방식으로 세어
     * 응답만으로 가입 여부를 알 수 없게 한다. 실패 기록은 오류로 끝나도 남아야 해서 롤백하지 않는다
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Login login(String email, String rawPassword) {
        memberMapper.lockLogin(email); // 같은 계정에 동시에 온 시도를 한 줄로 세워 5번을 넘겨 시도하지 못하게 한다
        Instant since = Instant.now().minus(LOGIN_FAILURE_WINDOW);
        if (memberMapper.countLoginFailures(email, since) >= LOGIN_FAILURE_LIMIT) {
            throw new ApiException(MemberErrors.MEM_1008);
        }
        Member member = memberMapper.findByEmail(email);
        if (member == null || !passwordEncoder.matches(rawPassword, member.passwordHash())) {
            memberMapper.insertLoginFailure(email);
            if (member != null && memberMapper.countLoginFailures(email, since) >= LOGIN_FAILURE_LIMIT) {
                operationLog.audit(member.id(), "LOGIN_BLOCKED", "MEMBER", member.id().toString(), "5분 동안 5회 실패");
            }
            throw new ApiException(MemberErrors.MEM_1002);
        }
        operationLog.audit(member.id(), "LOGIN", "MEMBER", member.id().toString(), null);
        return new Login(member, issuePair(member.id()));
    }

    @Transactional
    public TokenPair refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ApiException(ErrorCode.COM_0002);
        }
        Member member = memberMapper.findMemberByToken(hash(refreshToken), "REFRESH");
        if (member == null) {
            throw new ApiException(ErrorCode.COM_0002);
        }
        memberMapper.deleteToken(hash(refreshToken)); // 갱신 시 교체 (13.4)
        return issuePair(member.id());
    }

    @Transactional
    public void logout(Long memberId) {
        memberMapper.deleteTokensOfMember(memberId);
    }

    @Override
    public AuthMember authenticate(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return null;
        }
        Member member = memberMapper.findMemberByToken(hash(accessToken), "ACCESS");
        return member == null ? null : new AuthMember(member.id(), member.name(), member.role());
    }

    /** 만료 토큰 정리 */
    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void cleanupExpiredTokens() {
        memberMapper.deleteExpiredTokens();
        memberMapper.deleteLoginFailuresBefore(Instant.now().minus(Duration.ofDays(1)));
    }

    private TokenPair issuePair(Long memberId) {
        String access = newToken();
        String refresh = newToken();
        memberMapper.insertToken(memberId, hash(access), "ACCESS", Instant.now().plus(ACCESS_TTL));
        memberMapper.insertToken(memberId, hash(refresh), "REFRESH", Instant.now().plus(REFRESH_TTL));
        return new TokenPair(access, refresh);
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
