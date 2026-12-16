package com.reservepay.notification.service;

import com.reservepay.notification.mapper.OutboxMapper;
import com.reservepay.notification.mapper.PushMapper;
import com.reservepay.notification.model.Notification;
import com.reservepay.notification.model.PushSubscription;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 알림 발송: 대기 테이블의 채널로 처리 — 명세 5.5. 푸시는 도착이 보장되지 않는다(5.3) */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private final OutboxMapper outboxMapper;
    private final PushMapper pushMapper;
    private final PushSender pushSender;

    public NotificationDispatcher(OutboxMapper outboxMapper, PushMapper pushMapper, PushSender pushSender) {
        this.outboxMapper = outboxMapper;
        this.pushMapper = pushMapper;
        this.pushSender = pushSender;
    }

    @Scheduled(fixedDelay = 5_000)
    public void dispatch() {
        for (Notification n : outboxMapper.findPendingNotifications()) {
            try {
                List<PushSubscription> subs = pushMapper.findByMember(n.memberId());
                subs.forEach(s -> pushSender.send(s, n.title(), n.body(), n.link()));
            } catch (Exception e) {
                log.error("push send failed notificationId={}", n.id(), e);
            } finally {
                // 구독이 없어도 발송 완료로 처리: 미도착 대비는 화면 표시가 담당 (5.3)
                outboxMapper.markNotificationSent(n.id());
            }
        }
    }
}
