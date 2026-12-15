package com.reservepay.member;

import com.reservepay.config.AuthFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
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

    public record SetPasswordRequest(@NotBlank @Pattern(regexp = "\\d{6}") String password,
                                     String currentPassword) {}

    @PutMapping("/members/pay-password")
    public Map<String, Object> setPassword(@RequestBody @Validated SetPasswordRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        payAuthService.setPassword(member.id(), req.password(), req.currentPassword());
        return Map.of("result", "OK");
    }

    public record ConfirmRequest(@NotBlank String password,
                                 @NotBlank @Pattern(regexp = "ORDER|AUTO_PAY") String targetType,
                                 @NotNull Long targetId,
                                 @NotNull Long amount) {}

    /** 결제 직전 인증: 일회용 확인 토큰 발급 — 설계서 13.5 */
    @PostMapping("/payment-auth/confirmations")
    public Map<String, Object> confirm(@RequestBody @Validated ConfirmRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        String token = payAuthService.issueConfirmation(member.id(), req.password(),
                req.targetType(), req.targetId(), req.amount());
        return Map.of("confirmationToken", token, "expiresInSeconds", 300);
    }
}
