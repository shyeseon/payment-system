package com.reservepay.member.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.member.dto.PasskeyConfirmRequest;
import com.reservepay.member.dto.PasskeyOptionsRequest;
import com.reservepay.member.dto.PasskeyPaymentOptionsRequest;
import com.reservepay.member.dto.PasskeyRegisterRequest;
import com.reservepay.member.dto.PasskeyResponse;
import com.reservepay.member.service.PasskeyService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 패스키 등록과 결제 인증 — 명세 13.5 */
@RestController
@RequestMapping("/api/v1")
public class PasskeyController {

    private final PasskeyService passkeyService;

    public PasskeyController(PasskeyService passkeyService) {
        this.passkeyService = passkeyService;
    }

    @PostMapping("/members/passkeys/options")
    public Map<String, Object> registrationOptions(@RequestBody @Validated PasskeyOptionsRequest req,
                                                   HttpServletRequest request) {
        return passkeyService.registrationOptions(memberId(request), req.password());
    }

    @PostMapping("/members/passkeys")
    public PasskeyResponse register(@RequestBody @Validated PasskeyRegisterRequest req, HttpServletRequest request) {
        return PasskeyResponse.from(passkeyService.register(memberId(request), req));
    }

    @GetMapping("/members/passkeys")
    public List<PasskeyResponse> my(HttpServletRequest request) {
        return passkeyService.findByMember(memberId(request)).stream().map(PasskeyResponse::from).toList();
    }

    @DeleteMapping("/members/passkeys/{id}")
    public Map<String, Object> delete(@PathVariable Long id, HttpServletRequest request) {
        passkeyService.delete(memberId(request), id);
        return Map.of("deleted", true);
    }

    @PostMapping("/payment-auth/passkey/options")
    public Map<String, Object> paymentOptions(@RequestBody @Validated PasskeyPaymentOptionsRequest req,
                                              HttpServletRequest request) {
        return passkeyService.paymentOptions(memberId(request), req.targetType(), req.targetId(), req.amount());
    }

    /** 결제 비밀번호 인증과 같은 확인 토큰을 돌려준다 */
    @PostMapping("/payment-auth/passkey/confirmations")
    public Map<String, Object> confirm(@RequestBody @Validated PasskeyConfirmRequest req, HttpServletRequest request) {
        return Map.of("confirmationToken", passkeyService.confirm(memberId(request), req), "expiresInSeconds", 300);
    }

    private static Long memberId(HttpServletRequest request) {
        return AuthFilter.requireMember(request).id();
    }
}
