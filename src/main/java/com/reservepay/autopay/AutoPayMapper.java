package com.reservepay.autopay;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AutoPayMapper {

    record AutoPayRequest(Long id, Long orderId, Long restaurantId, Long memberId, Long amount,
                          Long pointAmount, Long cardAmount, String status, Long paymentId, Long billingKeyId,
                          String failReason, Instant expiresAt, Instant decidedAt,
                          Instant createdAt, Instant updatedAt) {

        public static final String PENDING_APPROVAL = "PENDING_APPROVAL";
        public static final String CHARGING = "CHARGING";
        public static final String PAID = "PAID";
        public static final String DECLINED = "DECLINED";
        public static final String EXPIRED = "EXPIRED";
        public static final String CANCELED = "CANCELED";
        public static final String FAILED = "FAILED";
        public static final String REFUNDED = "REFUNDED";
    }

    @Select("""
            INSERT INTO auto_payment_request(order_id, restaurant_id, member_id, amount, card_amount,
                                             status, billing_key_id, expires_at)
            VALUES (#{orderId}, #{restaurantId}, #{memberId}, #{amount}, #{amount},
                    'PENDING_APPROVAL', #{billingKeyId}, #{expiresAt})
            RETURNING id
            """)
    Long insert(@Param("orderId") Long orderId, @Param("restaurantId") Long restaurantId,
                @Param("memberId") Long memberId, @Param("amount") long amount,
                @Param("billingKeyId") Long billingKeyId, @Param("expiresAt") Instant expiresAt);

    @Select("SELECT * FROM auto_payment_request WHERE id = #{id}")
    AutoPayRequest findById(Long id);

    @Select("SELECT * FROM auto_payment_request WHERE member_id = #{memberId} ORDER BY id DESC LIMIT 50")
    List<AutoPayRequest> findByMember(Long memberId);

    @Select("SELECT * FROM auto_payment_request WHERE restaurant_id = #{restaurantId} ORDER BY id DESC LIMIT 100")
    List<AutoPayRequest> findByRestaurant(Long restaurantId);

    /** 상태 전이: 조건부 UPDATE — 중복 승인·중복 청구 방지 */
    @Update("""
            UPDATE auto_payment_request SET status = #{to}, decided_at = now(), updated_at = now()
            WHERE id = #{id} AND status = #{from}
            """)
    int transition(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    @Update("""
            UPDATE auto_payment_request SET status = 'PAID', point_amount = #{pointAmount},
                   card_amount = #{cardAmount}, payment_id = #{paymentId}, decided_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'CHARGING'
            """)
    int markPaid(@Param("id") Long id, @Param("pointAmount") long pointAmount,
                 @Param("cardAmount") long cardAmount, @Param("paymentId") Long paymentId);

    @Update("""
            UPDATE auto_payment_request SET status = 'FAILED', fail_reason = #{reason}, decided_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'CHARGING'
            """)
    int markFailed(@Param("id") Long id, @Param("reason") String reason);

    /** 청구 중 상태로 오래 멈춘 건 (서버 중단 등) */
    @Select("SELECT * FROM auto_payment_request WHERE status = 'CHARGING' AND updated_at < now() - interval '10 minutes'")
    List<AutoPayRequest> findStuckCharging();

    /** 5분 안에 응답 없으면 만료 — 설계서 5.3 */
    @Select("""
            UPDATE auto_payment_request SET status = 'EXPIRED', decided_at = now(), updated_at = now()
            WHERE status = 'PENDING_APPROVAL' AND expires_at < now()
            RETURNING id, order_id, restaurant_id, member_id, amount, point_amount, card_amount, status,
                      payment_id, billing_key_id, fail_reason, expires_at, decided_at, created_at, updated_at
            """)
    List<AutoPayRequest> expireDue();
}
