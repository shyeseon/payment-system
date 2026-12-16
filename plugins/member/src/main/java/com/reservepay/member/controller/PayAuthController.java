package com.reservepay.member.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.member.dto.ConfirmRequest;
import com.reservepay.member.dto.SetPasswordRequest;
import com.reservepay.member.service.PayAuthService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Validated
public class PayAuthController {

    private final PayAuthService payAuthService;

    public PayAuthController(PayAuthService payAuthService) {
        this.payAuthService = payAuthService;
    }

    @PutMapping("/members/pay-password")
    public Map<String, Object> setPassword(@RequestBody @Validated SetPasswordRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        payAuthService.setPassword(member.id(), req.password(), req.currentPassword());
        return Map.of("result", "OK");
    }

    /** 결제 직전 인증: 일회용 확인 토큰 발급 — 명세 13.5 */
    @PostMapping("/payment-auth/confirmations")
    public Map<String, Object> confirm(@RequestBody @Validated ConfirmRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        String token = payAuthService.issueConfirmation(member.id(), req.password(),
                req.targetType(), req.targetId(), req.amount());
        return Map.of("confirmationToken", token, "expiresInSeconds", 300);
    }

    /** 운영자: 결제 비밀번호 잠금 해제 — 명세 13.5 */
    @PostMapping("/admin/members/{memberId}/pay-password/unlock")
    public Map<String, Object> unlock(@PathVariable Long memberId, HttpServletRequest request) {
        AuthMember admin = AuthFilter.requireMember(request);
        payAuthService.unlock(admin.id(), memberId);
        return Map.of("result", "OK");
    }
}
