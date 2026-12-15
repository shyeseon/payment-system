package com.reservepay.payment;

/**
 * 라우팅 계층의 정규화된 PG 인터페이스 — 설계서 3.3, 6.3.
 * 매핑에 없는 상태값은 실패가 아니라 UNKNOWN(확인 중)으로 다룬다.
 */
public interface PgClient {

    String channel();

    /** 결제 조회 (검증의 주 경로 — 4.2 6단계, 4.5) */
    PgResult getPayment(String paymentKey);

    /** 취소. 부분 취소 금액 지정 */
    PgResult cancel(String paymentKey, long cancelAmount, String reason);

    /** 빌링키 청구 — 설계서 5.3. 발급은 PG 결제창 직접 전달 방식이라 여기 없음 (5.2) */
    PgResult chargeBillingKey(String billingKey, String paymentKey, long amount);

    enum PgStatus { APPROVED, PARTIAL_CANCELED, CANCELED, FAILED, NOT_FOUND, UNKNOWN }

    record PgResult(PgStatus status, String pgTxId, Long amount, Long canceledAmount, String raw) {
        public static PgResult notFound() {
            return new PgResult(PgStatus.NOT_FOUND, null, null, null, null);
        }
        public static PgResult unknown(String raw) {
            return new PgResult(PgStatus.UNKNOWN, null, null, null, raw);
        }
    }
}
