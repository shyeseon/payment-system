package com.reservepay.contracts;

/** 운영 플러그인이 제공. 호출한 쪽의 트랜잭션에 참여한다. 돈과 관련된 기록이라 빠지면 앱이 기동하지 않는다 */
public interface OperationLog {

    /** 거래 이력 — 명세 15장 */
    void history(Long orderId, Long paymentId, String event, String fromStatus, String toStatus,
                 String actor, String detail);

    /** 감사 기록 — 명세 15장 */
    void audit(Long actorMemberId, String action, String targetType, String targetId, String detail);

    /** 수동 확인 큐 — 명세 9.5 */
    void review(String kind, String refType, Long refId, String reason);

    /** 경보를 올린다. 같은 key의 경보가 열려 있으면 횟수만 늘린다 — 명세 15장. 호출한 쪽의 트랜잭션과 무관하게 남는다 */
    void alert(String key, String message);

    /** 원인이 사라진 경보를 닫는다 */
    void resolveAlert(String key);
}
