package com.reservepay.push;

/** 발송 채널 추상화: 앱 푸시로 교체 가능 — 설계서 12.3 */
public interface PushSender {

    void send(PushMapper.Subscription subscription, String title, String body, String link);
}
