package com.reservepay.notification.service;

import com.reservepay.notification.model.PushSubscription;

/** 발송 채널 추상화: 앱 푸시로 교체 가능 — 명세 12.3 */
public interface PushSender {

    /** DELIVERED: 푸시 서비스가 받음, RETRY: 잠시 뒤 다시, GONE: 구독이 사라짐, REJECTED: 다시 보내도 안 됨 */
    enum Result { DELIVERED, RETRY, GONE, REJECTED }

    /** 브라우저가 구독할 때 쓰는 서버 공개 키. 필요 없으면 빈 문자열 */
    String publicKey();

    /** 이 구독으로 발송할 수 있는지 */
    boolean accepts(String endpoint, String subscriptionJson);

    Result send(PushSubscription subscription, String title, String body, String link);
}
