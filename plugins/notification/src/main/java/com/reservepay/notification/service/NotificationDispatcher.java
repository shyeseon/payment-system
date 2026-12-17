package com.reservepay.notification.service;

import com.reservepay.notification.mapper.OutboxMapper;
import com.reservepay.notification.mapper.PushMapper;
import com.reservepay.notification.model.Notification;
import com.reservepay.notification.model.PushSubscription;
import com.reservepay.notification.service.PushSender.Result;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 알림 발송: 대기 테이블의 채널로 처리 — 명세 5.5. 푸시는 도착이 보장되지 않는다(5.3) */
@Component
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    /** 재발송 3회 (17.2). 자동결제 승인이 5분 뒤 만료되므로 그 안에 모두 시도한다 */
    private static final Duration[] BACKOFF = {
            Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofSeconds(60)};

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
                finish(n, pushMapper.findByMember(n.memberId()).stream().map(s -> deliver(n, s)).toList());
            } catch (Exception e) {
                log.error("push dispatch failed notificationId={}", n.id(), e);
            }
        }
    }

    private Result deliver(Notification n, PushSubscription subscription) {
        Result result;
        try {
            result = pushSender.send(subscription, n.title(), n.body(), n.link());
        } catch (Exception e) {
            log.error("push send failed notificationId={}", n.id(), e);
            result = Result.REJECTED;
        }
        if (result == Result.GONE) {
            pushMapper.delete(subscription.memberId(), subscription.endpoint()); // 고객이 알림을 껐거나 구독이 만료됨
        }
        return result;
    }

    private void finish(Notification n, List<Result> results) {
        // 한 기기라도 받았으면 끝낸다. 다시 보내면 받은 기기에 중복으로 뜬다.
        // 구독이 없어도 발송 완료로 처리: 미도착 대비는 화면 표시가 담당 (5.3)
        if (results.isEmpty() || results.contains(Result.DELIVERED)) {
            outboxMapper.markNotificationSent(n.id());
        } else if (results.contains(Result.RETRY) && n.attempts() < BACKOFF.length) {
            outboxMapper.retryNotification(n.id(), Instant.now().plus(BACKOFF[n.attempts()]));
        } else {
            outboxMapper.markNotificationFailed(n.id());
        }
    }
}
