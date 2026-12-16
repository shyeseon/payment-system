package com.reservepay.payment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PaymentMapper {

    @Select("""
            INSERT INTO payment(payment_key, order_id, kind, method, amount, remaining_cancelable, status, pg_channel)
            VALUES (#{paymentKey}, #{orderId}, 'DEPOSIT', #{method}, #{amount}, #{amount}, 'PENDING', #{pgChannel})
            RETURNING id
            """)
    Long insert(@Param("paymentKey") String paymentKey, @Param("orderId") Long orderId,
                @Param("method") String method, @Param("amount") long amount, @Param("pgChannel") String pgChannel);

    /**
     * 자동결제(식사비): 청구 전에 `확인 중`으로 먼저 기록한다.
     * 청구 도중 서버가 멈추거나 응답을 못 받아도 이 결제 ID로 PG에 조회할 수 있다 — 설계서 5.3, 5.4
     */
    @Select("""
            INSERT INTO payment(payment_key, order_id, kind, method, amount, remaining_cancelable, status,
                                pg_channel, confirming_reason, confirm_deadline, next_requery_at)
            VALUES (#{paymentKey}, #{orderId}, 'MEAL', 'CARD', #{amount}, #{amount}, 'CONFIRMING',
                    #{pgChannel}, 'CHARGE_REQUESTED', #{deadline}, #{nextRequeryAt})
            RETURNING id
            """)
    Long insertMealCharging(@Param("paymentKey") String paymentKey, @Param("orderId") Long orderId,
                            @Param("amount") long amount, @Param("pgChannel") String pgChannel,
                            @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    @Select("SELECT * FROM payment WHERE payment_key = #{paymentKey}")
    Payment findByKey(String paymentKey);

    @Select("SELECT * FROM payment WHERE id = #{id}")
    Payment findById(Long id);

    @Select("SELECT * FROM payment WHERE order_id = #{orderId} ORDER BY id DESC")
    List<Payment> findByOrderId(Long orderId);

    /** 승인 요청 직전 기록: PG 결제 키를 남기고 `확인 중`으로 바꿔 좌석 만료와 겹치지 않게 한다 */
    @Update("""
            UPDATE payment SET status = 'CONFIRMING', pg_payment_key = #{pgPaymentKey},
                   confirming_reason = 'CONFIRM_REQUESTED', confirm_deadline = #{deadline},
                   next_requery_at = #{nextRequeryAt}, updated_at = now()
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int startConfirm(@Param("id") Long id, @Param("pgPaymentKey") String pgPaymentKey,
                     @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    /** 좌석 선점 만료: 승인 요청이 시작된 결제(`확인 중`)는 건드리지 않음 (4.5) */
    @Update("""
            UPDATE payment SET status = 'FAILED', raw_response = '{"reason":"HOLD_EXPIRED"}'::jsonb, updated_at = now()
            WHERE id = #{id} AND status = 'PENDING'
            """)
    int expirePending(Long id);

    /** 웹훅 수신 시 재조회를 앞당김 (4.5) */
    @Update("""
            UPDATE payment SET next_requery_at = now()
            WHERE id = #{id} AND status = 'CONFIRMING' AND next_requery_at IS NOT NULL
            """)
    int requeryNow(Long id);

    /** 결제 확정: 결제 ID와 상태 조건부 UPDATE — 설계서 6.7 */
    @Update("""
            UPDATE payment SET status = 'APPROVED', pg_tx_id = #{pgTxId}, approved_at = now(),
                   pg_payment_key = coalesce(#{pgPaymentKey}, pg_payment_key),
                   capture_date = #{captureDate}, raw_response = #{raw}::jsonb,
                   confirming_reason = NULL, confirm_deadline = NULL, next_requery_at = NULL, updated_at = now()
            WHERE id = #{id} AND status IN ('PENDING','CONFIRMING')
            """)
    int markApproved(@Param("id") Long id, @Param("pgPaymentKey") String pgPaymentKey, @Param("pgTxId") String pgTxId,
                     @Param("captureDate") LocalDate captureDate, @Param("raw") String raw);

    @Update("""
            UPDATE payment SET status = 'FAILED', raw_response = #{raw}::jsonb, updated_at = now()
            WHERE id = #{id} AND status IN ('PENDING','CONFIRMING')
            """)
    int markFailed(@Param("id") Long id, @Param("raw") String raw);

    /** 확인 중 진입/연장: 사유, 기한, 다음 재조회 시각 기록 — 설계서 4.5, 17.2 */
    @Update("""
            UPDATE payment SET status = 'CONFIRMING', confirming_reason = #{reason},
                   confirm_deadline = COALESCE(confirm_deadline, #{deadline}),
                   next_requery_at = #{nextRequeryAt}, requery_count = requery_count + 1, updated_at = now()
            WHERE id = #{id} AND status IN ('PENDING','CONFIRMING')
            """)
    int markConfirming(@Param("id") Long id, @Param("reason") String reason,
                       @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    /** 수동 확인 큐로 넘어간 건은 재조회 대상에서 제외 (기한 소진) */
    @Update("UPDATE payment SET next_requery_at = NULL, updated_at = now() WHERE id = #{id} AND status = 'CONFIRMING'")
    int stopRequery(Long id);

    /** 취소 반영: 남은 취소 가능 금액 조건부 차감 — 설계서 13.3 */
    @Update("""
            UPDATE payment SET remaining_cancelable = remaining_cancelable - #{amount},
                   status = CASE WHEN remaining_cancelable - #{amount} <= 0 THEN 'CANCELED' ELSE 'PARTIAL_CANCELED' END,
                   updated_at = now()
            WHERE id = #{id} AND status IN ('APPROVED','PARTIAL_CANCELED') AND remaining_cancelable >= #{amount}
            """)
    int applyCancel(@Param("id") Long id, @Param("amount") long amount);

    @Select("""
            SELECT * FROM payment
            WHERE kind = #{kind} AND status = 'CONFIRMING' AND next_requery_at <= now()
            ORDER BY next_requery_at LIMIT 50
            """)
    List<Payment> findRequeryDue(String kind);

    // ---- 정산/잔액용 집계 ----

    @Select("SELECT coalesce(sum(amount),0) FROM payment WHERE status IN ('APPROVED','PARTIAL_CANCELED','CANCELED') AND capture_date = #{date}")
    long sumApprovedOn(LocalDate date);

    record InternalSettleRow(Long paymentId, String paymentKey, String pgTxId, Long amount) {}

    @Select("""
            SELECT id AS payment_id, payment_key, pg_tx_id, amount FROM payment
            WHERE status IN ('APPROVED','PARTIAL_CANCELED','CANCELED') AND capture_date = #{date}
            """)
    List<InternalSettleRow> findApprovedOn(LocalDate date);
}
