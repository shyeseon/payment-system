package com.reservepay.websecurity;

import com.reservepay.core.plugin.Plugin;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;

/** 웹 보안: 위조 방지 토큰, 콘텐츠 보안 정책, 보안 헤더, HTTPS 강제 — 명세 13.4, 13.6 */
@AutoConfiguration
@ComponentScan
public class WebSecurityPlugin implements Plugin {

    public static final String CSP_REPORT_PATH = "/api/v1/csp-reports";

    @Override
    public String id() {
        return "web-security";
    }

    @Override
    public int order() {
        return 5;
    }

    @Override
    public List<String> publicPaths() {
        return List.of(CSP_REPORT_PATH);
    }
}
