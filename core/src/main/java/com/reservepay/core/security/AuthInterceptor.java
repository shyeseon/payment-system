package com.reservepay.core.security;

import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.servlet.HandlerInterceptor;

/** 로그인을 요구하고, 플러그인이 정한 주소별 권한을 확인한다 — 명세 13.3 */
public class AuthInterceptor implements HandlerInterceptor {

    private final Map<String, String> requiredRoles;

    public AuthInterceptor(Map<String, String> requiredRoles) {
        this.requiredRoles = requiredRoles;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        AuthMember member = AuthFilter.requireMember(request);
        // getRequestURI()는 디코딩 전 값이라 /api/v1/%61dmin/ 같은 주소로 권한 검사를 피할 수 있다
        String path = request.getServletPath();
        requiredRoles.forEach((prefix, role) -> {
            if (path.startsWith(prefix) && !role.equals(member.role())) {
                throw new ApiException(ErrorCode.COM_0003);
            }
        });
        return true;
    }
}
