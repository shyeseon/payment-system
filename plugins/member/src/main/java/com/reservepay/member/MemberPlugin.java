package com.reservepay.member;

import com.reservepay.core.plugin.Plugin;
import com.reservepay.member.model.Member;
import java.util.List;
import java.util.Map;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 회원: 가입, 로그인, 결제 비밀번호, 패스키 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.member.mapper")
public class MemberPlugin implements Plugin {

    @Override
    public String id() {
        return "member";
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public List<String> publicPaths() {
        return List.of("/api/v1/members/signup", "/api/v1/auth/login", "/api/v1/auth/refresh");
    }

    @Override
    public Map<String, String> requiredRoles() {
        return Map.of("/api/v1/owner/", Member.ROLE_OWNER, "/api/v1/admin/", Member.ROLE_ADMIN);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
