package com.reservepay.notification.service;

import com.reservepay.contracts.StatusSource;
import com.reservepay.notification.mapper.OutboxMapper;
import java.util.List;
import org.springframework.stereotype.Component;

/** 알림 지표 — 명세 15. 경보 기준은 명세에 없어 출발값으로 둔 것이다 */
@Component
public class NotificationStatus implements StatusSource {

    private static final long PENDING_ALERT = 100;

    private final OutboxMapper outboxMapper;

    public NotificationStatus(OutboxMapper outboxMapper) {
        this.outboxMapper = outboxMapper;
    }

    @Override
    public List<Metric> metrics() {
        return List.of(new Metric("notification.pending", outboxMapper.countPendingNotifications(), PENDING_ALERT,
                "발송을 기다리는 알림 수"));
    }
}
