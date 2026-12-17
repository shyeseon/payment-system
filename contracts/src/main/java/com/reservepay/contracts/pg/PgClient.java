package com.reservepay.contracts.pg;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * PG 플러그인이 구현하는 정규화된 인터페이스 — 명세 3.3, 6.3.
 * 매핑에 없는 상태값은 실패가 아니라 UNKNOWN(확인 중)으로 다룬다.
 * 호출은 결제 플러그인의 라우터를 거친다. 결제를 만든 채널로만 조회·취소해야 하기 때문이다.
 */
public interface PgClient {

    String channel();

    /** 이 채널이 지원하는 기능. 새 결제의 채널을 고를 때 쓴다 — 명세 6.3 */
    Set<Capability> capabilities();

    /** 화면이 결제창을 열 때 쓰는 공개 키. 필요 없는 PG는 빈 문자열 */
    default String clientKey() {
        return "";
    }

    /** 승인에 PG가 발급한 결제 키가 필요한지 (토스는 결제창 인증 후 받은 paymentKey가 있어야 승인 가능) */
    boolean requiresPgPaymentKey();

    /** 승인: 결제창 인증이 끝난 결제를 서버가 확정한다. 같은 결제의 재호출은 멱등 */
    PgResult confirm(PgRef ref, long amount);

    /** 결제 조회 (`확인 중` 해소의 주 경로 — 4.5) */
    PgResult getPayment(PgRef ref);

    /** 취소. remaining은 취소 직전의 취소 가능 금액으로, PG 잔액과 다르면 PG가 거절해 이중 환불을 막는다 */
    PgResult cancel(PgRef ref, long cancelAmount, long remaining, String reason, String idempotencyKey);

    /** 카드 등록창 인증 결과(authKey)를 빌링키로 교환 — 명세 5.2 */
    IssuedBillingKey issueBillingKey(String authKey, String customerKey);

    /** 빌링키 청구 — 명세 5.3 */
    PgResult chargeBillingKey(String billingKey, String customerKey, PgRef ref, long amount, String orderName);

    /** 대사용 거래 내역. 별도로 수집할 필요가 없는 채널은 비어 있음 */
    default Optional<List<PgTransaction>> transactions(LocalDate date) {
        return Optional.empty();
    }

    enum Capability { CARD, EASY_PAY, INSTALLMENT, PARTIAL_CANCEL, BILLING }

    /** AUTHENTICATED: 고객 인증만 끝났고 아직 승인 전(돈이 움직이지 않음) */
    enum PgStatus { AUTHENTICATED, APPROVED, PARTIAL_CANCELED, CANCELED, FAILED, NOT_FOUND, UNKNOWN }

    /** paymentKey: 우리가 만든 결제 ID, pgPaymentKey: PG가 발급한 결제 키(없을 수 있음) */
    record PgRef(String paymentKey, String pgPaymentKey) {}

    record IssuedBillingKey(String billingKey, String cardLabel) {}

    /** type: PAYMENT | CANCEL */
    record PgTransaction(String type, String pgTxId, String paymentKey, long amount) {}

    /** installmentMonths: 실제 할부 개월. 0은 일시불, PG가 알려 주지 않으면 null */
    record PgResult(PgStatus status, String pgPaymentKey, String pgTxId, Long amount, Long canceledAmount,
                    Instant approvedAt, Integer installmentMonths, String raw) {
        public static PgResult of(PgStatus status, String raw) {
            return new PgResult(status, null, null, null, null, null, null, raw);
        }
        public static PgResult notFound() {
            return of(PgStatus.NOT_FOUND, null);
        }
        public static PgResult unknown(String raw) {
            return of(PgStatus.UNKNOWN, raw);
        }
        public static PgResult failed(String raw) {
            return of(PgStatus.FAILED, raw);
        }
    }
}
