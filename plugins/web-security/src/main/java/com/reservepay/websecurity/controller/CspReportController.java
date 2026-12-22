package com.reservepay.websecurity.controller;

import com.reservepay.websecurity.WebSecurityPlugin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 브라우저가 보내는 콘텐츠 보안 정책 위반 보고. 강제로 바꾸기 전에 무엇이 막힐지 로그로 확인한다 — 명세 13.6 */
@RestController
public class CspReportController {

    private static final Logger log = LoggerFactory.getLogger(CspReportController.class);
    private static final int MAX_LOGGED = 1000;

    @PostMapping(WebSecurityPlugin.CSP_REPORT_PATH)
    public ResponseEntity<Void> report(@RequestBody(required = false) byte[] body) {
        if (body != null && body.length > 0) {
            String text = new String(body, 0, Math.min(body.length, MAX_LOGGED), java.nio.charset.StandardCharsets.UTF_8);
            log.warn("csp violation: {}", text.replaceAll("[\\r\\n]", " ")); // 줄바꿈을 넣어 로그를 꾸미지 못하게 함
        }
        return ResponseEntity.noContent().build();
    }
}
