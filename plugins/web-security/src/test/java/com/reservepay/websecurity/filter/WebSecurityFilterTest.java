package com.reservepay.websecurity.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.reservepay.contracts.WebOrigins;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class WebSecurityFilterTest {

    private final CsrfFilter csrf = new CsrfFilter();

    @Test
    void 로그인_쿠키가_있는데_토큰_헤더가_없으면_거절한다() throws Exception {
        MockHttpServletRequest request = post(new Cookie("access_token", "a"), new Cookie("csrf_token", "t"));
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = run(request, chain);
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("SEC-4001"));
        assertNull(chain.getRequest()); // 컨트롤러까지 가지 않음
    }

    @Test
    void 헤더와_쿠키가_다르면_거절한다() throws Exception {
        MockHttpServletRequest request = post(new Cookie("refresh_token", "r"), new Cookie("csrf_token", "t"));
        request.addHeader(CsrfFilter.HEADER, "other");
        assertEquals(403, run(request, new MockFilterChain()).getStatus());
    }

    @Test
    void 헤더와_쿠키가_같으면_통과한다() throws Exception {
        MockHttpServletRequest request = post(new Cookie("access_token", "a"), new Cookie("csrf_token", "t"));
        request.addHeader(CsrfFilter.HEADER, "t");
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(request, chain).getStatus());
        assertNotNull(chain.getRequest());
    }

    @Test
    void 로그인_쿠키가_없는_요청과_조회는_검사하지_않는다() throws Exception {
        assertEquals(200, run(post(), new MockFilterChain()).getStatus()); // 웹훅, 로그인
        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v1/orders/my");
        get.setCookies(new Cookie("access_token", "a"));
        assertEquals(200, run(get, new MockFilterChain()).getStatus());
    }

    @Test
    void 토큰_쿠키가_없으면_내려주고_HTTPS에서는_이름과_Secure가_달라진다() throws Exception {
        String plain = run(new MockHttpServletRequest("GET", "/"), new MockFilterChain()).getHeader("Set-Cookie");
        assertTrue(plain.startsWith("csrf_token=") && !plain.contains("Secure") && !plain.contains("HttpOnly"));
        MockHttpServletRequest https = new MockHttpServletRequest("GET", "/");
        https.setSecure(true);
        String secure = run(https, new MockFilterChain()).getHeader("Set-Cookie");
        assertTrue(secure.startsWith("__Host-csrf_token=") && secure.contains("Secure"));
    }

    @Test
    void 콘텐츠_보안_정책은_플러그인이_알린_출처만_허용한다() {
        WebOrigins toss = new WebOrigins() {
            @Override
            public List<String> scripts() {
                return List.of("https://js.tosspayments.com");
            }

            @Override
            public List<String> frames() {
                return List.of("https://*.tosspayments.com");
            }
        };
        String csp = SecurityHeadersFilter.buildCsp(List.of(toss));
        assertTrue(csp.contains("script-src 'self' https://js.tosspayments.com;"));
        assertTrue(csp.contains("frame-src 'self' https://*.tosspayments.com;"));
        assertTrue(csp.contains("connect-src 'self';"));
        assertTrue(csp.contains("frame-ancestors 'none'"));
        assertTrue(!csp.contains("script-src 'self' 'unsafe-inline'"));
    }

    @Test
    void HTTPS를_강제하면_평문_요청을_돌려보내고_HTTPS_응답에는_HSTS를_붙인다() throws Exception {
        SecurityHeadersFilter filter = new SecurityHeadersFilter(List.of(), "enforce", true);
        MockHttpServletRequest plain = new MockHttpServletRequest("POST", "/api/v1/orders");
        plain.setServerName("pay.example.com");
        plain.setQueryString("a=1");
        MockHttpServletResponse redirected = new MockHttpServletResponse();
        filter.doFilter(plain, redirected, new MockFilterChain());
        assertEquals(308, redirected.getStatus());
        assertEquals("https://pay.example.com/api/v1/orders?a=1", redirected.getHeader("Location"));

        MockHttpServletRequest https = new MockHttpServletRequest("GET", "/api/v1/restaurants");
        https.setSecure(true);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(https, response, new MockFilterChain());
        assertEquals("max-age=31536000; includeSubDomains", response.getHeader("Strict-Transport-Security"));
        assertEquals("DENY", response.getHeader("X-Frame-Options"));
        assertNotNull(response.getHeader("Content-Security-Policy"));
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, MockFilterChain chain) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        csrf.doFilter(request, response, chain);
        return response;
    }

    private static MockHttpServletRequest post(Cookie... cookies) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/orders");
        if (cookies.length > 0) {
            request.setCookies(cookies);
        }
        return request;
    }
}
