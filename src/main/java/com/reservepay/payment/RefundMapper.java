package com.reservepay.payment;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RefundMapper {

    @Select("""
            INSERT INTO refund_request(order_id, payment_id, refund_key, amount, reason, status)
            VALUES (#{orderId}, #{paymentId}, #{refundKey}, #{amount}, #{reason}, 'REQUESTED')
            RETURNING id
            """)
    Long insert(@Param("orderId") Long orderId, @Param("paymentId") Long paymentId,
                @Param("refundKey") String refundKey, @Param("amount") long amount, @Param("reason") String reason);

    @Select("SELECT * FROM refund_request WHERE id = #{id}")
    RefundRequest findById(Long id);

    @Select("SELECT * FROM refund_request WHERE order_id = #{orderId} AND refund_key = #{refundKey}")
    RefundRequest findByKey(@Param("orderId") Long orderId, @Param("refundKey") String refundKey);

    @Select("SELECT * FROM refund_request WHERE order_id = #{orderId} ORDER BY id DESC")
    List<RefundRequest> findByOrder(Long orderId);

    @Update("""
            UPDATE refund_request SET status = 'DONE', done_at = now()
            WHERE id = #{id} AND status IN ('REQUESTED','RETRY_WAIT')
            """)
    int markDone(Long id);

    @Update("""
            UPDATE refund_request SET status = 'RETRY_WAIT', retry_count = retry_count + 1, next_retry_at = #{nextRetryAt}
            WHERE id = #{id} AND status IN ('REQUESTED','RETRY_WAIT')
            """)
    int markRetryWait(@Param("id") Long id, @Param("nextRetryAt") Instant nextRetryAt);

    @Update("UPDATE refund_request SET status = 'FAILED' WHERE id = #{id} AND status IN ('REQUESTED','RETRY_WAIT')")
    int markFailed(Long id);

    /** 첫 시도 중 서버가 멈춰 REQUESTED로 남은 건도 포함 */
    @Select("""
            SELECT * FROM refund_request
            WHERE (status = 'RETRY_WAIT' AND next_retry_at <= now())
               OR (status = 'REQUESTED' AND created_at < now() - interval '2 minutes')
            ORDER BY coalesce(next_retry_at, created_at) LIMIT 50
            """)
    List<RefundRequest> findRetryDue();

    @Select("""
            SELECT coalesce(sum(amount),0) FROM refund_request
            WHERE status = 'DONE' AND (done_at AT TIME ZONE 'Asia/Seoul')::date = #{date}
            """)
    long sumRefundedOn(LocalDate date);

    record CancelSettleRow(Long id, String refundKey, Long paymentId, Long amount, String paymentKey, String pgTxId) {}

    @Select("""
            SELECT r.id, r.refund_key, r.payment_id, r.amount, p.payment_key, p.pg_tx_id
            FROM refund_request r JOIN payment p ON p.id = r.payment_id
            WHERE r.status = 'DONE' AND (r.done_at AT TIME ZONE 'Asia/Seoul')::date = #{date}
            """)
    List<CancelSettleRow> findRefundsDoneOn(LocalDate date);
}
