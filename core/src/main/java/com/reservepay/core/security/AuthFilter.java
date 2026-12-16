package com.reservepay.core.security;

import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** 접근 토큰 쿠키 → 회원 로드. 권한 강제는 AuthInterceptor가 담당 */
@Component
@Order(2)
public class AuthFilter extends OncePerRequestFilter {

    public static final String ATTR_MEMBER = "authMember";

    private final Authenticator authenticator;

    public AuthFilter(Authenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = readCookie(request);
        if (token != null) {
            AuthMember member = authenticator.authenticate(token);
            if (member != null) {
                request.setAttribute(ATTR_MEMBER, member);
            }
        }
        chain.doFilter(request, response);
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie c : cookies) {
            if (c.getName().equals("access_token")) {
                return c.getValue();
            }
        }
        return null;
    }

    public static AuthMember currentMember(HttpServletRequest request) {
        return (AuthMember) request.getAttribute(ATTR_MEMBER);
    }

    public static AuthMember requireMember(HttpServletRequest request) {
        AuthMember member = currentMember(request);
        if (member == null) {
            throw new ApiException(ErrorCode.COM_0002);
        }
        return member;
    }
}
