package com.reservepay.contracts;

import com.reservepay.contracts.pg.PgClient.PgResult;
import java.time.Instant;
import java.util.List;

/** 결제 플러그인이 제공. 등록 카드로 식사비를 청구하는 데 필요한 기능 */
public interface CardCharges {

    /** 카드 등록창 인증 결과를 빌링키로 바꾼다 */
    IssuedCard issueCard(Long memberId, String authKey);

    /** 청구하기 전에 `확인 중`인 결제를 먼저 기록한다. 호출한 쪽의 트랜잭션에 참여 */
    Charge start(Long orderId, long amount, String pgChannel);

    /** PG에 청구. 트랜잭션 밖에서 부른다 */
    PgResult charge(Charge charge, String billingKey, Long memberId, String orderName);

    /** PG에서 청구 결과 조회 */
    PgResult lookup(Charge charge);

    /** 결과를 다시 확인할 때가 된 청구 */
    List<Charge> findDue();

    /** 승인 반영. 호출한 쪽의 트랜잭션에 참여하고, 이미 반영됐으면 false */
    boolean approve(Charge charge, PgResult result);

    void fail(Charge charge, PgResult result);

    void checkLater(Charge charge, String reason, Instant next);

    /** 자동 확인을 멈춘다. 수동 확인 큐로 넘길 때 사용 */
    void stopChecking(Charge charge);

    /** 쓸 수 없게 된 승인을 취소 */
    void voidApproval(Charge charge, PgResult approved);

    void refund(Long orderId, Long paymentId, long amount, String reason, String refundKey);

    record IssuedCard(String pgChannel, String billingKey, String cardLabel) {}

    record Charge(Long paymentId, String paymentKey, String pgPaymentKey, String pgChannel, long amount,
                  Instant deadline) {}
}
