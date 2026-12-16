package com.reservepay.notification.service;

import com.reservepay.notification.model.PushSubscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * shortcut: 실제 웹 푸시(VAPID 서명 + RFC 8291 암호화) 대신 로그로 발송을 흉내 낸다.
 * 로컬 http에서는 서비스 워커 푸시가 동작하지 않으므로(명세 20.3 미확인 전제),
 * HTTPS 환경을 갖출 때 web-push 라이브러리 구현체로 교체
 */
@Component
public class LogPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LogPushSender.class);

    @Override
    public void send(PushSubscription subscription, String title, String body, String link) {
        log.info("[push] member={} endpoint={} title={} body={} link={}",
                subscription.memberId(), subscription.endpoint(), title, body, link);
    }
}
