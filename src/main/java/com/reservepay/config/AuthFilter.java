package com.reservepay.config;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.member.AuthService;
import com.reservepay.member.Member;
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

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String token = readCookie(request);
        if (token != null) {
            Member member = authService.authenticate(token);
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

    public static Member currentMember(HttpServletRequest request) {
        return (Member) request.getAttribute(ATTR_MEMBER);
    }

    public static Member requireMember(HttpServletRequest request) {
        Member member = currentMember(request);
        if (member == null) {
            throw new ApiException(ErrorCode.COM_0002);
        }
        return member;
    }
}
