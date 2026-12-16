package com.reservepay.contracts;

/**
 * 예약할 때 매장 자동결제를 신청할 수 있는 조건 — 명세 5.2.
 * 자동결제 플러그인은 등록 카드를, 알림 플러그인은 푸시 구독을 확인한다. 모두 만족해야 신청할 수 있다
 */
public interface AutoPayRequirement {

    enum Kind { CARD, PUSH }

    Kind kind();

    boolean satisfiedBy(Long memberId);
}
