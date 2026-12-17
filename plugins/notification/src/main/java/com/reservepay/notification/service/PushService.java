package com.reservepay.notification.service;

import com.reservepay.contracts.AutoPayRequirement;
import com.reservepay.contracts.event.DemoMembersCreated;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.notification.mapper.PushMapper;
import java.util.Map;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/** 푸시 구독 — 명세 5.5. 구독 정보는 기기 테이블에 저장 */
@Service
public class PushService implements AutoPayRequirement {

    private final PushMapper pushMapper;
    private final PushSender pushSender;

    public PushService(PushMapper pushMapper, PushSender pushSender) {
        this.pushMapper = pushMapper;
        this.pushSender = pushSender;
    }

    public String publicKey() {
        return pushSender.publicKey();
    }

    public void subscribe(Long memberId, String endpoint, String subscriptionJson) {
        if (!pushSender.accepts(endpoint, subscriptionJson)) {
            throw new ApiException(ErrorCode.COM_0001, Map.of("subscriptionJson", "브라우저가 만든 구독 정보가 아닙니다."));
        }
        pushMapper.upsert(memberId, endpoint, subscriptionJson);
    }

    public void unsubscribe(Long memberId, String endpoint) {
        pushMapper.delete(memberId, endpoint);
    }

    @EventListener
    public void seedDemo(DemoMembersCreated event) {
        pushMapper.upsert(event.customerId(), "seed-endpoint-" + event.customerId(), "{}");
    }

    @Override
    public Kind kind() {
        return Kind.PUSH;
    }

    @Override
    public boolean satisfiedBy(Long memberId) {
        return pushMapper.countByMember(memberId) > 0;
    }
}
