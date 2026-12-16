package com.reservepay.contracts;

/** 회원 플러그인이 제공 */
public interface Members {

    /** PG에 넘기는 구매자 식별 키. 유추할 수 없는 값 */
    String customerKey(Long memberId);

    /**
     * 결제 인증 토큰을 한 번 쓰고 없앤다. 대상·금액이 다르거나 만료됐으면 예외.
     * targetType: ORDER | AUTO_PAY
     */
    void consumePaymentAuth(Long memberId, String targetType, Long targetId, long amount, String token);
}
