package com.reservepay.order;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderMapper {

    @Select("""
            INSERT INTO orders(member_id, restaurant_id, seat_slot_id, slot_at, headcount, deposit_amount,
                               fee_rate_bps, refund_rule, status, idempotency_key, hold_expires_at, auto_pay)
            VALUES (#{memberId}, #{restaurantId}, #{seatSlotId}, #{slotAt}, #{headcount}, #{depositAmount},
                    #{feeRateBps}, #{refundRule}::jsonb, #{status}, #{idempotencyKey}, #{holdExpiresAt}, #{autoPay})
            RETURNING id
            """)
    Long insert(@Param("memberId") Long memberId, @Param("restaurantId") Long restaurantId,
                @Param("seatSlotId") Long seatSlotId, @Param("slotAt") Instant slotAt,
                @Param("headcount") int headcount, @Param("depositAmount") long depositAmount,
                @Param("feeRateBps") int feeRateBps, @Param("refundRule") String refundRule,
                @Param("status") String status, @Param("idempotencyKey") String idempotencyKey,
                @Param("holdExpiresAt") Instant holdExpiresAt, @Param("autoPay") boolean autoPay);

    @Select("SELECT * FROM orders WHERE id = #{id}")
    Order findById(Long id);

    @Select("SELECT * FROM orders WHERE member_id = #{memberId} AND idempotency_key = #{key}")
    Order findByIdempotencyKey(@Param("memberId") Long memberId, @Param("key") String key);

    @Select("SELECT * FROM orders WHERE member_id = #{memberId} ORDER BY created_at DESC LIMIT 100")
    List<Order> findByMember(Long memberId);

    @Select("""
            SELECT * FROM orders WHERE restaurant_id = #{restaurantId}
              AND slot_at >= #{from} AND slot_at < #{to} ORDER BY slot_at
            """)
    List<Order> findByRestaurantBetween(@Param("restaurantId") Long restaurantId,
                                        @Param("from") Instant from, @Param("to") Instant to);

    /** 상태 전이: 정의된 이동만 허용, 조건부 UPDATE — 설계서 6.5, 6.7 */
    @Update("""
            UPDATE orders SET status = #{to}, updated_at = now()
            WHERE id = #{id} AND status = #{from}
            """)
    int transition(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    @Update("""
            UPDATE orders SET status = #{to}, confirmed_by = #{confirmedBy}, updated_at = now()
            WHERE id = #{id} AND status IN ('CONFIRMED','AWAITING_CONFIRM')
            """)
    int confirmVisitOrNoShow(@Param("id") Long id, @Param("to") String to, @Param("confirmedBy") String confirmedBy);

    /** 예약금 없는 예약의 동시 보유 제한 — 설계서 4.6 */
    @Select("""
            SELECT count(*) FROM orders
            WHERE member_id = #{memberId} AND deposit_amount = 0 AND status IN ('CONFIRMED','AWAITING_CONFIRM')
            """)
    int countActiveNoDeposit(Long memberId);

    @Select("""
            SELECT * FROM orders
            WHERE status = 'PENDING_PAYMENT' AND hold_expires_at < now() ORDER BY hold_expires_at LIMIT 100
            """)
    List<Order> findExpiredHolds();

    /** 예약일이 지난 확정 건 → 확정 대기 (4.3) */
    @Update("UPDATE orders SET status = 'AWAITING_CONFIRM', updated_at = now() WHERE status = 'CONFIRMED' AND slot_at < now()")
    int sweepToAwaitingConfirm();

    /** 기한(3일)이 지난 확정 대기 건 (4.3) */
    @Select("SELECT * FROM orders WHERE status = 'AWAITING_CONFIRM' AND slot_at < #{before} ORDER BY slot_at LIMIT 200")
    List<Order> findAwaitingOverdue(Instant before);
}
