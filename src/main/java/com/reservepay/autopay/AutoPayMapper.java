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

    /** 승인 → 청구 중. 포인트·카드 금액과 결제 행을 함께 기록해 서버가 멈춰도 이어서 처리할 수 있게 한다 (5.4) */
    @Update("""
            UPDATE auto_payment_request SET status = 'CHARGING', point_amount = #{pointAmount},
                   card_amount = #{cardAmount}, payment_id = #{paymentId}, billing_key_id = #{billingKeyId},
                   decided_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'PENDING_APPROVAL'
            """)
    int startCharge(@Param("id") Long id, @Param("pointAmount") long pointAmount,
                    @Param("cardAmount") long cardAmount, @Param("paymentId") Long paymentId,
                    @Param("billingKeyId") Long billingKeyId);

    @Select("SELECT * FROM auto_payment_request WHERE payment_id = #{paymentId}")
    AutoPayRequest findByPaymentId(Long paymentId);

    @Update("""
            UPDATE auto_payment_request SET status = 'FAILED', fail_reason = #{reason}, decided_at = now(), updated_at = now()
            WHERE id = #{id} AND status = 'CHARGING'
            """)
    int markFailed(@Param("id") Long id, @Param("reason") String reason);

    /** 5분 안에 응답 없으면 만료 — 설계서 5.3 */
    @Select("""
            UPDATE auto_payment_request SET status = 'EXPIRED', decided_at = now(), updated_at = now()
            WHERE status = 'PENDING_APPROVAL' AND expires_at < now()
            RETURNING id, order_id, restaurant_id, member_id, amount, point_amount, card_amount, status,
                      payment_id, billing_key_id, fail_reason, expires_at, decided_at, created_at, updated_at
            """)
    List<AutoPayRequest> expireDue();
}
