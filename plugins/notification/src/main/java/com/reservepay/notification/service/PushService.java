package com.reservepay.notification.service;

import com.reservepay.contracts.AutoPayRequirement;
import com.reservepay.contracts.event.DemoMembersCreated;
import com.reservepay.notification.mapper.PushMapper;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/** 푸시 구독 — 명세 5.5. 구독 정보는 기기 테이블에 저장 */
@Service
public class PushService implements AutoPayRequirement {

    private final PushMapper pushMapper;

    public PushService(PushMapper pushMapper) {
        this.pushMapper = pushMapper;
    }

    public void subscribe(Long memberId, String endpoint, String subscriptionJson) {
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
