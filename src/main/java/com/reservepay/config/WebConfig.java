package com.reservepay.config;

import com.reservepay.common.ApiException;
import com.reservepay.common.ErrorCode;
import com.reservepay.member.Member;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.encrypt.Encryptors;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@EnableScheduling
public class WebConfig implements WebMvcConfigurer {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** 빌링키 암호화(AES-GCM) — 설계서 5.2, 13.8. 키는 환경변수로 주입, 기본값은 로컬 데모용 */
    @Bean
    public TextEncryptor textEncryptor(@Value("${reservepay.crypto.password}") String password,
                                       @Value("${reservepay.crypto.salt}") String saltHex) {
        return Encryptors.delux(password, saltHex);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AuthInterceptor())
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns(
                        "/api/v1/members/signup",
                        "/api/v1/auth/login",
                        "/api/v1/auth/refresh",
                        "/api/v1/restaurants/**",   // 조회 공개
                        "/api/v1/webhooks/**",      // PG 웹훅 (서명 검증은 수신 측에서)
                        "/api/v1/status"            // 기능 상태 (9.6)
                );
    }

    /** /owner/** 는 OWNER, /admin/** 는 ADMIN, 그 외 /api/v1/** 는 로그인 필요 — 설계서 13.3 */
    static class AuthInterceptor implements HandlerInterceptor {
        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            Member member = AuthFilter.currentMember(request);
            if (member == null) {
                throw new ApiException(ErrorCode.COM_0002);
            }
            // getRequestURI()는 디코딩 전 값이라 /api/v1/%61dmin/ 같은 주소로 권한 검사를 피할 수 있다
            String path = request.getServletPath();
            if (path.startsWith("/api/v1/owner/") && !Member.ROLE_OWNER.equals(member.role())) {
                throw new ApiException(ErrorCode.COM_0003);
            }
            if (path.startsWith("/api/v1/admin/") && !Member.ROLE_ADMIN.equals(member.role())) {
                throw new ApiException(ErrorCode.COM_0003);
            }
            return true;
        }
    }
}
