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

    /** 자동결제(식사비): 빌링키 청구는 동기 확정이라 승인 상태로 바로 기록 — 설계서 5.3 */
    @Select("""
            INSERT INTO payment(payment_key, order_id, kind, method, amount, remaining_cancelable, status,
                                pg_channel, pg_tx_id, approved_at, capture_date)
            VALUES (#{paymentKey}, #{orderId}, 'MEAL', 'CARD', #{amount}, #{amount}, 'APPROVED',
                    #{pgChannel}, #{pgTxId}, now(), #{captureDate})
            RETURNING id
            """)
    Long insertApprovedMeal(@Param("paymentKey") String paymentKey, @Param("orderId") Long orderId,
                            @Param("amount") long amount, @Param("pgChannel") String pgChannel,
                            @Param("pgTxId") String pgTxId, @Param("captureDate") LocalDate captureDate);

    @Select("SELECT * FROM payment WHERE payment_key = #{paymentKey}")
    Payment findByKey(String paymentKey);

    @Select("SELECT * FROM payment WHERE id = #{id}")
    Payment findById(Long id);

    @Select("SELECT * FROM payment WHERE order_id = #{orderId} ORDER BY id DESC")
    List<Payment> findByOrderId(Long orderId);

    /** 결제 확정: 결제 ID와 상태 조건부 UPDATE — 설계서 6.7 */
    @Update("""
            UPDATE payment SET status = 'APPROVED', pg_tx_id = #{pgTxId}, approved_at = now(),
                   capture_date = #{captureDate}, raw_response = #{raw}::jsonb,
                   confirming_reason = NULL, confirm_deadline = NULL, next_requery_at = NULL, updated_at = now()
            WHERE id = #{id} AND status IN ('PENDING','CONFIRMING')
            """)
    int markApproved(@Param("id") Long id, @Param("pgTxId") String pgTxId,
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
            WHERE status = 'CONFIRMING' AND next_requery_at IS NOT NULL AND next_requery_at <= now()
            ORDER BY next_requery_at LIMIT 50
            """)
    List<Payment> findRequeryDue();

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
