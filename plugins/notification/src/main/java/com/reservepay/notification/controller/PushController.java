package com.reservepay.notification.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.core.security.AuthMember;
import com.reservepay.notification.dto.SubscribeRequest;
import com.reservepay.notification.dto.UnsubscribeRequest;
import com.reservepay.notification.service.PushService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 푸시 구독 저장 — 명세 5.5. 구독 정보는 기기 테이블에 저장 */
@RestController
@RequestMapping("/api/v1/push")
@Validated
public class PushController {

    private final PushService pushService;

    public PushController(PushService pushService) {
        this.pushService = pushService;
    }

    /** 브라우저가 구독할 때 쓰는 서버 공개 키. 비어 있으면 실제 푸시가 꺼져 있다 */
    @GetMapping("/public-key")
    public Map<String, Object> publicKey() {
        return Map.of("publicKey", pushService.publicKey());
    }

    @PostMapping("/subscriptions")
    public Map<String, Object> subscribe(@RequestBody @Validated SubscribeRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        pushService.subscribe(member.id(), req.endpoint(), req.subscriptionJson());
        return Map.of("result", "OK");
    }

    @DeleteMapping("/subscriptions")
    public Map<String, Object> unsubscribe(@RequestBody @Validated UnsubscribeRequest req, HttpServletRequest request) {
        AuthMember member = AuthFilter.requireMember(request);
        pushService.unsubscribe(member.id(), req.endpoint());
        return Map.of("result", "OK");
    }
}
