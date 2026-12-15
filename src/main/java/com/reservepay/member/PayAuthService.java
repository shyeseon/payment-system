package com.reservepay.member;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 결제 인증 — 설계서 13.5.
 * 대체 수단인 결제 비밀번호(6자리, 5회 실패 잠금)로 "방금 확인됨" 일회용 토큰을 발급한다.
 * 토큰은 대상(주문/자동결제 요청)과 금액에 묶이고 5분 유효, 한 번 쓰면 소멸.
 * shortcut: 웹 패스키(WebAuthn) 검증 미구현 — 프런트 구현체를 붙일 때 method=PASSKEY로 확장
 */
@Service
public class PayAuthService {

    private static final Duration CONFIRMATION_TTL = Duration.ofMinutes(5); // 확인 유효 시간 (13.5)

    private final PayAuthMapper payAuthMapper;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PayAuthService(PayAuthMapper payAuthMapper, PasswordEncoder encoder) {
        this.payAuthMapper = payAuthMapper;
        this.encoder = encoder;
    }

    /** 등록·변경. 이미 등록돼 있으면 현재 비밀번호 확인 필요 */
    public void setPassword(Long memberId, String newPassword, String currentPassword) {
        PayAuthMapper.PayPassword row = payAuthMapper.findPassword(memberId);
        if (row != null) {
            if (Boolean.TRUE.equals(row.locked())) {
                throw new ApiException(ErrorCode.MEM_1004);
            }
            verifyOrCount(memberId, row, currentPassword);
        }
        payAuthMapper.upsertPassword(memberId, encoder.encode(newPassword));
    }

    /** 결제 비밀번호 확인 후 일회용 인증 토큰 발급 */
    public String issueConfirmation(Long memberId, String password, String targetType, Long targetId, long amount) {
        PayAuthMapper.PayPassword row = payAuthMapper.findPassword(memberId);
        if (row == null) {
            throw new ApiException(ErrorCode.MEM_1005);
        }
        if (Boolean.TRUE.equals(row.locked())) {
            throw new ApiException(ErrorCode.MEM_1004);
        }
        verifyOrCount(memberId, row, password);
        payAuthMapper.resetFail(memberId);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        payAuthMapper.insertConfirmation(memberId, targetType, targetId, amount,
                AuthService.hash(token), "PASSWORD", Instant.now().plus(CONFIRMATION_TTL));
        return token;
    }

    /** 토큰 소비. 대상·금액 불일치, 재사용, 만료는 전부 같은 오류 */
    public void consume(Long memberId, String targetType, Long targetId, long amount, String token) {
        if (token == null
                || payAuthMapper.consumeConfirmation(AuthService.hash(token), memberId, targetType, targetId, amount) == 0) {
            throw new ApiException(ErrorCode.PAY_3006);
        }
    }

    public void unlock(Long memberId) {
        payAuthMapper.unlock(memberId);
    }

    @org.springframework.scheduling.annotation.Scheduled(cron = "0 40 4 * * *", zone = "Asia/Seoul")
    public void cleanupExpiredConfirmations() {
        payAuthMapper.deleteExpiredConfirmations();
    }

    private void verifyOrCount(Long memberId, PayAuthMapper.PayPassword row, String password) {
        if (password == null || !encoder.matches(password, row.passwordHash())) {
            payAuthMapper.increaseFail(memberId);
            PayAuthMapper.PayPassword after = payAuthMapper.findPassword(memberId);
            throw new ApiException(Boolean.TRUE.equals(after.locked()) ? ErrorCode.MEM_1004 : ErrorCode.MEM_1003);
        }
    }
}
