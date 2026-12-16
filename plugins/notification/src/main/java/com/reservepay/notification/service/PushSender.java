package com.reservepay.notification.service;

import com.reservepay.notification.model.PushSubscription;

/** 발송 채널 추상화: 앱 푸시로 교체 가능 — 명세 12.3 */
public interface PushSender {

    void send(PushSubscription subscription, String title, String body, String link);
}
