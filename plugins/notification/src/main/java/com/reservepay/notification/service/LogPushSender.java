package com.reservepay.notification.service;

import com.reservepay.notification.model.PushSubscription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** VAPID 키가 없을 때 쓰는 개발용 발송기. 로그로만 남긴다 */
public class LogPushSender implements PushSender {

    private static final Logger log = LoggerFactory.getLogger(LogPushSender.class);

    @Override
    public String publicKey() {
        return "";
    }

    @Override
    public boolean accepts(String endpoint, String subscriptionJson) {
        return true;
    }

    @Override
    public Result send(PushSubscription subscription, String title, String body, String link) {
        log.info("[push] member={} endpoint={} title={} body={} link={}",
                subscription.memberId(), host(subscription.endpoint()), title, body, link);
        return Result.DELIVERED;
    }

    /** 구독 주소는 그 자체가 발송 권한이라 호스트만 남긴다 */
    private static String host(String endpoint) {
        try {
            return java.net.URI.create(endpoint).getHost();
        } catch (RuntimeException e) {
            return "****";
        }
    }
}
