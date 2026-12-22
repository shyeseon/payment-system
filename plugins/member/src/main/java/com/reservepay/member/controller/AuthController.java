package com.reservepay.member.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.member.dto.LoginRequest;
import com.reservepay.member.dto.SignupRequest;
import com.reservepay.member.model.Member;
import com.reservepay.member.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Validated
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/members/signup")
    public Map<String, Object> signup(@RequestBody @Validated SignupRequest req) {
        Long id = authService.signup(req.email(), req.password(), req.name(), req.role());
        return Map.of("memberId", id);
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody @Validated LoginRequest req, HttpServletRequest request,
                                     HttpServletResponse response) {
        AuthService.Login login = authService.login(req.email(), req.password());
        writeCookies(request, response, login.tokens());
        Member member = login.member();
        return Map.of("memberId", member.id(), "name", member.name(), "role", member.role());
    }

    @PostMapping("/auth/refresh")
    public Map<String, Object> refresh(HttpServletRequest request, HttpServletResponse response) {
        AuthService.TokenPair pair = authService.refresh(readCookie(request, "refresh_token"));
        writeCookies(request, response, pair);
        return Map.of("refreshed", true);
    }

    @PostMapping("/auth/logout")
    public Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) {
        AuthMember member = AuthFilter.currentMember(request);
        if (member != null) {
            authService.logout(member.id());
        }
        addCookie(request, response, "access_token", "", 0);
        addCookie(request, response, "refresh_token", "", 0);
        return Map.of("loggedOut", true);
    }

    @GetMapping("/members/me")
    public Map<String, Object> me(HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        return Map.of("memberId", member.id(), "name", member.name(), "role", member.role());
    }

    private void writeCookies(HttpServletRequest request, HttpServletResponse response, AuthService.TokenPair pair) {
        addCookie(request, response, "access_token", pair.accessToken(), AuthService.ACCESS_TTL.toSeconds());
        addCookie(request, response, "refresh_token", pair.refreshToken(), AuthService.REFRESH_TTL.toSeconds());
    }

    private void addCookie(HttpServletRequest request, HttpServletResponse response, String name, String value,
                           long maxAgeSeconds) {
        // SameSite=Lax: 결제창 복귀 시 쿠키 유지 — 명세 13.4. HTTPS로 들어온 요청이면 Secure를 붙인다 (13.6)
        ResponseCookie cookie = ResponseCookie.from(name, value)
                .httpOnly(true).secure(request.isSecure()).sameSite("Lax").path("/").maxAge(maxAgeSeconds).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (c.getName().equals(name)) {
                return c.getValue();
            }
        }
        return null;
    }
}
