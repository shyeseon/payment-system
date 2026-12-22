package com.reservepay.websecurity.filter;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.websecurity.WebSecurityPlugin;
import com.reservepay.websecurity.model.WebSecurityErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

/**
 * 위조 방지 토큰 — 명세 13.4, 13.6.
 * 쿠키로 내려준 값을 화면이 읽어 헤더에 다시 실어 보낸다. 다른 사이트는 우리 쿠키를 읽을 수 없어 헤더를 채우지 못한다.
 * 로그인 쿠키가 없는 요청은 검사하지 않는다. 쿠키 없이 오는 웹훅과 헤더로 인증하는 앱 요청이 여기에 해당한다
 */
@Component
@Order(3)
public class CsrfFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-CSRF-Token";
    public static final String COOKIE = "csrf_token";
    /** HTTPS에서는 하위 도메인이 덮어쓸 수 없는 이름을 쓴다 */
    public static final String SECURE_COOKIE = "__Host-csrf_token";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> SESSION_COOKIES = Set.of("access_token", "refresh_token");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SecureRandom random = new SecureRandom();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String cookieName = request.isSecure() ? SECURE_COOKIE : COOKIE;
        String token = readCookie(request, cookieName);
        if (token == null) {
            issue(request, response, cookieName);
        }
        if (mustCheck(request) && !matches(token, request.getHeader(HEADER))) {
            reject(response);
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean mustCheck(HttpServletRequest request) {
        if (SAFE_METHODS.contains(request.getMethod())
                || WebSecurityPlugin.CSP_REPORT_PATH.equals(request.getServletPath())) { // 브라우저가 직접 보내는 위반 보고
            return false;
        }
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        for (Cookie cookie : cookies) {
            if (SESSION_COOKIES.contains(cookie.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean matches(String cookieToken, String headerToken) {
        return cookieToken != null && headerToken != null && MessageDigest.isEqual(
                cookieToken.getBytes(StandardCharsets.UTF_8), headerToken.getBytes(StandardCharsets.UTF_8));
    }

    /** 화면이 읽어야 하므로 HttpOnly를 붙이지 않는다. 로그인 정보가 아니라 읽혀도 쓸모가 없다 */
    private void issue(HttpServletRequest request, HttpServletResponse response, String cookieName) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        ResponseCookie cookie = ResponseCookie.from(cookieName, Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
                .httpOnly(false).secure(request.isSecure()).sameSite("Lax").path("/").build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** 공통 예외 처리기를 거치지 않는 자리라 같은 형식으로 직접 쓴다 */
    private static void reject(HttpServletResponse response) throws IOException {
        ErrorCode code = WebSecurityErrors.SEC_4001;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code.code());
        body.put("message", code.message());
        body.put("action", code.action());
        body.put("traceId", MDC.get("traceId"));
        body.put("details", Map.of());
        response.setStatus(code.httpStatus());
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(MAPPER.writeValueAsString(body));
    }

    private static String readCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookie.getName().equals(name)) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
