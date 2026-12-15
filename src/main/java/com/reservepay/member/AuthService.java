package com.reservepay.member;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 토큰은 불투명 랜덤 값을 해시로 DB 보관 (쿠키는 HttpOnly) — 설계서 13.4.
 * 접근 토큰 15분, 갱신 토큰 14일. 갱신 토큰은 쓸 때마다 교체.
 */
@Service
public class AuthService {

    public static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    public static final Duration REFRESH_TTL = Duration.ofDays(14);

    private final MemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom random = new SecureRandom();

    public AuthService(MemberMapper memberMapper, PasswordEncoder passwordEncoder) {
        this.memberMapper = memberMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public record TokenPair(String accessToken, String refreshToken) {}

    @Transactional
    public Long signup(String email, String rawPassword, String name, String role) {
        try {
            return memberMapper.insert(email, passwordEncoder.encode(rawPassword), name, role);
        } catch (DuplicateKeyException e) {
            throw new ApiException(ErrorCode.MEM_1001);
        }
    }

    @Transactional
    public TokenPair login(String email, String rawPassword) {
        Member member = memberMapper.findByEmail(email);
        if (member == null || !passwordEncoder.matches(rawPassword, member.passwordHash())) {
            throw new ApiException(ErrorCode.MEM_1002);
        }
        return issuePair(member.id());
    }

    @Transactional
    public TokenPair refresh(String refreshToken) {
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

    public Member authenticate(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return null;
        }
        return memberMapper.findMemberByToken(hash(accessToken), "ACCESS");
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
