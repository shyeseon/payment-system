package com.reservepay.member;

import com.reservepay.config.AuthFilter;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
    private final MemberMapper memberMapper;

    public AuthController(AuthService authService, MemberMapper memberMapper) {
        this.authService = authService;
        this.memberMapper = memberMapper;
    }

    public record SignupRequest(@Email @NotBlank String email,
                                @Size(min = 8, max = 72) String password,
                                @NotBlank String name,
                                @Pattern(regexp = "CUSTOMER|OWNER") String role) {}

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    @PostMapping("/members/signup")
    public Map<String, Object> signup(@RequestBody @Validated SignupRequest req) {
        Long id = authService.signup(req.email(), req.password(), req.name(), req.role());
        return Map.of("memberId", id);
    }

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody @Validated LoginRequest req, HttpServletResponse response) {
        AuthService.TokenPair pair = authService.login(req.email(), req.password());
        writeCookies(response, pair);
        Member member = memberMapper.findByEmail(req.email());
        return Map.of("memberId", member.id(), "name", member.name(), "role", member.role());
    }

    @PostMapping("/auth/refresh")
    public Map<String, Object> refresh(HttpServletRequest request, HttpServletResponse response) {
        AuthService.TokenPair pair = authService.refresh(readCookie(request, "refresh_token"));
        writeCookies(response, pair);
        return Map.of("refreshed", true);
    }

    @PostMapping("/auth/logout")
    public Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) {
        Member member = AuthFilter.currentMember(request);
        if (member != null) {
            authService.logout(member.id());
        }
        expireCookie(response, "access_token");
        expireCookie(response, "refresh_token");
        return Map.of("loggedOut", true);
    }

    @GetMapping("/members/me")
    public Map<String, Object> me(HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        return Map.of("memberId", member.id(), "name", member.name(), "role", member.role());
    }

    private void writeCookies(HttpServletResponse response, AuthService.TokenPair pair) {
        addCookie(response, "access_token", pair.accessToken(), AuthService.ACCESS_TTL.toSeconds());
        addCookie(response, "refresh_token", pair.refreshToken(), AuthService.REFRESH_TTL.toSeconds());
    }

    private void addCookie(HttpServletResponse response, String name, String value, long maxAgeSeconds) {
        // SameSite=Lax: 결제창 복귀 시 쿠키 유지 — 설계서 13.4. secure는 로컬 http라 끔. 운영 전환 시 true
        ResponseCookie cookie = ResponseCookie.from(name, value)
                .httpOnly(true).sameSite("Lax").path("/").maxAge(maxAgeSeconds).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void expireCookie(HttpServletResponse response, String name) {
        addCookie(response, name, "", 0);
    }

    static String readCookie(HttpServletRequest request, String name) {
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
