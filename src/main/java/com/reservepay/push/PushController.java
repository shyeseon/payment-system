package com.reservepay.push;

import com.reservepay.config.AuthFilter;
import com.reservepay.member.Member;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 푸시 구독 저장 — 설계서 5.5. 구독 정보는 기기 테이블에 저장 */
@RestController
@RequestMapping("/api/v1/push/subscriptions")
@Validated
public class PushController {

    private final PushMapper pushMapper;

    public PushController(PushMapper pushMapper) {
        this.pushMapper = pushMapper;
    }

    public record SubscribeRequest(@NotBlank @Size(max = 500) String endpoint,
                                   @NotBlank @Size(max = 2000) String subscriptionJson) {}

    @PostMapping
    public Map<String, Object> subscribe(@RequestBody @Validated SubscribeRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        pushMapper.upsert(member.id(), req.endpoint(), req.subscriptionJson());
        return Map.of("result", "OK");
    }

    public record UnsubscribeRequest(@NotBlank @Size(max = 500) String endpoint) {}

    @DeleteMapping
    public Map<String, Object> unsubscribe(@RequestBody @Validated UnsubscribeRequest req, HttpServletRequest request) {
        Member member = AuthFilter.requireMember(request);
        pushMapper.delete(member.id(), req.endpoint());
        return Map.of("result", "OK");
    }
}
