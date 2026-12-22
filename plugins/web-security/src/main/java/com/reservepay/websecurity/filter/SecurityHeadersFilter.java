package com.reservepay.websecurity.filter;

import com.reservepay.contracts.WebOrigins;
import com.reservepay.websecurity.WebSecurityPlugin;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 보안 헤더와 HTTPS 강제 — 명세 13.6.
 * 콘텐츠 보안 정책은 인라인 스크립트를 막고, 결제창처럼 플러그인이 알린 출처만 허용한다.
 * 보고 전용(report)으로 시작해 위반이 없는 것을 확인한 뒤 강제(enforce)로 바꾼다
 */
@Component
@Order(0)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    private static final String HEALTH_PATH = "/actuator/health";

    private final String cspHeader;   // 끄면 null
    private final String csp;
    private final boolean forceHttps;

    public SecurityHeadersFilter(List<WebOrigins> origins,
                                 @Value("${CSP_MODE:report}") String cspMode,
                                 @Value("${FORCE_HTTPS:false}") boolean forceHttps) {
        this.cspHeader = switch (cspMode) {
            case "enforce" -> "Content-Security-Policy";
            case "report" -> "Content-Security-Policy-Report-Only";
            case "off" -> null;
            default -> throw new IllegalStateException("CSP_MODE는 report, enforce, off 중 하나: " + cspMode);
        };
        this.csp = buildCsp(origins);
        this.forceHttps = forceHttps;
    }

    static String buildCsp(List<WebOrigins> origins) {
        return String.join("; ",
                "default-src 'self'",
                "script-src 'self'" + join(origins, WebOrigins::scripts),
                "frame-src 'self'" + join(origins, WebOrigins::frames),
                "connect-src 'self'" + join(origins, WebOrigins::connects),
                "img-src 'self' data: https:",
                "style-src 'self' 'unsafe-inline'",
                "object-src 'none'",
                "base-uri 'self'",
                "form-action 'self'",
                "frame-ancestors 'none'",   // 우리 화면이 남의 프레임에 들어가는 것을 막음. 결제창을 여는 frame-src와는 별개
                "report-uri " + WebSecurityPlugin.CSP_REPORT_PATH);
    }

    private static String join(List<WebOrigins> origins, Function<WebOrigins, List<String>> pick) {
        StringBuilder joined = new StringBuilder();
        origins.stream().flatMap(o -> pick.apply(o).stream()).distinct().forEach(o -> joined.append(' ').append(o));
        return joined.toString();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (forceHttps && !request.isSecure() && !HEALTH_PATH.equals(request.getServletPath())) {
            // 308은 메서드와 본문을 그대로 다시 보내게 한다
            String query = request.getQueryString();
            response.setStatus(HttpServletResponse.SC_PERMANENT_REDIRECT);
            response.setHeader("Location", "https://" + request.getServerName() + request.getRequestURI()
                    + (query == null ? "" : "?" + query));
            return;
        }
        if (request.isSecure()) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
        }
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        if (cspHeader != null) {
            response.setHeader(cspHeader, csp);
        }
        chain.doFilter(request, response);
    }
}
