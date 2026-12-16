package com.reservepay.notification;

import com.reservepay.core.plugin.Plugin;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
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
}
