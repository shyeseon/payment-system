package com.reservepay.notification.service;

import com.reservepay.contracts.Notifications;
import com.reservepay.notification.mapper.OutboxMapper;
import org.springframework.stereotype.Service;

/** 알림을 발송 대기로 저장한다. 실제 발송은 NotificationDispatcher가 비동기로 한다 */
@Service
public class NotificationService implements Notifications {

    private final OutboxMapper outboxMapper;

    public NotificationService(OutboxMapper outboxMapper) {
        this.outboxMapper = outboxMapper;
    }

    @Override
    public void send(Long memberId, String title, String body, String link) {
        outboxMapper.insertNotification(memberId, title, body, link);
    }
}
