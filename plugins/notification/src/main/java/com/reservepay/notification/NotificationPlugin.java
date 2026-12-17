package com.reservepay.notification;

import com.reservepay.core.plugin.Plugin;
import com.reservepay.notification.service.LogPushSender;
import com.reservepay.notification.service.PushSender;
import com.reservepay.notification.service.WebPushSender;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

/** 알림: 푸시 구독과 발송 */
@AutoConfiguration
@ComponentScan
@MapperScan("com.reservepay.notification.mapper")
public class NotificationPlugin implements Plugin {

    @Override
    public String id() {
        return "notification";
    }

    @Override
    public int order() {
        return 40;
    }

    /** VAPID 키가 있으면 실제 웹 푸시, 없으면 로그로만 남긴다. 키는 scripts/VapidKeys.java로 만든다 */
    @Bean
    public PushSender pushSender(@Value("${VAPID_PUBLIC_KEY:}") String publicKey,
                                 @Value("${VAPID_PRIVATE_KEY:}") String privateKey,
                                 @Value("${VAPID_SUBJECT:}") String subject) {
        return privateKey.isBlank() ? new LogPushSender() : new WebPushSender(publicKey, privateKey, subject);
    }
}
