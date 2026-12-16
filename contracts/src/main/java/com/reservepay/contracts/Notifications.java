package com.reservepay.contracts;

/** 알림 플러그인이 제공. 호출한 쪽의 트랜잭션에 참여해 발송 대기로 저장한다. 플러그인이 없으면 {@link #NONE} */
public interface Notifications {

    /** link는 눌렀을 때 열 화면. 없으면 null */
    void send(Long memberId, String title, String body, String link);

    default void send(Long memberId, String title, String body) {
        send(memberId, title, body, null);
    }

    Notifications NONE = (memberId, title, body, link) -> {};
}
