package com.reservepay.member.service;

import com.reservepay.contracts.Members;
import com.reservepay.contracts.OperationLog;
import com.reservepay.core.exception.ApiException;
import com.reservepay.member.mapper.MemberMapper;
import com.reservepay.member.mapper.PayAuthMapper;
import com.reservepay.member.model.MemberErrors;
import com.reservepay.member.model.PayPassword;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 결제 인증 — 명세 13.5.
 * 결제 비밀번호(6자리, 5회 실패 잠금)나 패스키(PasskeyService)로 "방금 확인됨" 일회용 토큰을 발급한다.
 * 토큰은 대상(주문/자동결제 요청)과 금액에 묶이고 5분 유효, 한 번 쓰면 소멸.
 */
@Service
public class PayAuthService implements Members {

    private static final Duration CONFIRMATION_TTL = Duration.ofMinutes(5); // 확인 유효 시간 (13.5)

    private final PayAuthMapper payAuthMapper;
    private final MemberMapper memberMapper;
    private final OperationLog operationLog;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    public PayAuthService(PayAuthMapper payAuthMapper, MemberMapper memberMapper, OperationLog operationLog,
                          PasswordEncoder encoder) {
        this.payAuthMapper = payAuthMapper;
        this.memberMapper = memberMapper;
        this.operationLog = operationLog;
        this.encoder = encoder;
    }

    /** 등록·변경. 이미 등록돼 있으면 현재 비밀번호 확인 필요 */
    public void setPassword(Long memberId, String newPassword, String currentPassword) {
        PayPassword row = payAuthMapper.findPassword(memberId);
        if (row != null) {
            if (Boolean.TRUE.equals(row.locked())) {
                throw new ApiException(MemberErrors.MEM_1004);
            }
            verifyOrCount(memberId, row, currentPassword);
        }
        payAuthMapper.upsertPassword(memberId, encoder.encode(newPassword));
    }

    /** 결제 비밀번호 확인 후 일회용 인증 토큰 발급 */
    public String issueConfirmation(Long memberId, String password, String targetType, Long targetId, long amount) {
        checkPassword(memberId, password);
        return issueToken(memberId, targetType, targetId, amount, "PASSWORD");
    }

    /** 결제 비밀번호 확인. 틀리면 실패 횟수를 세고 맞으면 초기화한다 */
    void checkPassword(Long memberId, String password) {
        PayPassword row = payAuthMapper.findPassword(memberId);
        if (row == null) {
            throw new ApiException(MemberErrors.MEM_1005);
        }
        if (Boolean.TRUE.equals(row.locked())) {
            throw new ApiException(MemberErrors.MEM_1004);
        }
        verifyOrCount(memberId, row, password);
        payAuthMapper.resetFail(memberId);
    }

    /** 인증을 마친 뒤 일회용 확인 토큰 발급. method: PASSWORD | PASSKEY */
    String issueToken(Long memberId, String targetType, Long targetId, long amount, String method) {
        String token = randomToken();
        payAuthMapper.insertConfirmation(memberId, targetType, targetId, amount,
                AuthService.hash(token), method, Instant.now().plus(CONFIRMATION_TTL));
        return token;
    }

    String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 토큰 소비. 대상·금액 불일치, 재사용, 만료는 전부 같은 오류 */
    @Override
    public void consumePaymentAuth(Long memberId, String targetType, Long targetId, long amount, String token) {
        if (token == null
                || payAuthMapper.consumeConfirmation(AuthService.hash(token), memberId, targetType, targetId, amount) == 0) {
            throw new ApiException(MemberErrors.PAY_3006);
        }
    }

    @Override
    public String customerKey(Long memberId) {
        return memberMapper.findCustomerKey(memberId);
    }

    /** 운영자의 잠금 해제 */
    public void unlock(Long adminId, Long memberId) {
        payAuthMapper.unlock(memberId);
        operationLog.audit(adminId, "PAY_PASSWORD_UNLOCK", "MEMBER", memberId.toString(), null);
    }

    @Scheduled(cron = "0 40 4 * * *", zone = "Asia/Seoul")
    public void cleanupExpiredConfirmations() {
        payAuthMapper.deleteExpiredConfirmations();
    }

    private void verifyOrCount(Long memberId, PayPassword row, String password) {
        if (password == null || !encoder.matches(password, row.passwordHash())) {
            payAuthMapper.increaseFail(memberId);
            PayPassword after = payAuthMapper.findPassword(memberId);
            throw new ApiException(Boolean.TRUE.equals(after.locked()) ? MemberErrors.MEM_1004 : MemberErrors.MEM_1003);
        }
    }
}
