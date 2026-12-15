package com.reservepay.point;

import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PointMapper {

    record Balance(Long memberId, Long balance, Long reserved) {}

    record LedgerRow(Long id, Long memberId, String kind, Long amount, String refType, Long refId,
                     java.time.Instant createdAt) {}

    @Select("SELECT * FROM point_balance WHERE member_id = #{memberId}")
    Balance find(Long memberId);

    /** 예약: 사용 가능(보유 − 예약 중) 안에서만, 조건부 UPDATE — 설계서 5.4 */
    @Update("""
            UPDATE point_balance SET reserved = reserved + #{amount}
            WHERE member_id = #{memberId} AND balance - reserved >= #{amount}
            """)
    int reserve(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 예약 해제 (카드 청구 실패 보상) */
    @Update("""
            UPDATE point_balance SET reserved = reserved - #{amount}
            WHERE member_id = #{memberId} AND reserved >= #{amount}
            """)
    int release(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 확정: 예약분을 실제 차감 */
    @Update("""
            UPDATE point_balance SET balance = balance - #{amount}, reserved = reserved - #{amount}
            WHERE member_id = #{memberId} AND reserved >= #{amount} AND balance >= #{amount}
            """)
    int confirmUse(@Param("memberId") Long memberId, @Param("amount") long amount);

    @Insert("""
            INSERT INTO point_balance(member_id, balance) VALUES (#{memberId}, #{amount})
            ON CONFLICT (member_id) DO UPDATE SET balance = point_balance.balance + #{amount}
            """)
    void add(@Param("memberId") Long memberId, @Param("amount") long amount);

    /** 적립 회수: 이미 써 버렸으면 0행 (회수 불가) */
    @Update("""
            UPDATE point_balance SET balance = balance - #{amount}
            WHERE member_id = #{memberId} AND balance - reserved >= #{amount}
            """)
    int deduct(@Param("memberId") Long memberId, @Param("amount") long amount);

    @Insert("""
            INSERT INTO point_ledger(member_id, kind, amount, ref_type, ref_id)
            VALUES (#{memberId}, #{kind}, #{amount}, #{refType}, #{refId})
            """)
    void insertLedger(@Param("memberId") Long memberId, @Param("kind") String kind, @Param("amount") long amount,
                      @Param("refType") String refType, @Param("refId") Long refId);

    @Select("SELECT * FROM point_ledger WHERE member_id = #{memberId} ORDER BY id DESC LIMIT 50")
    List<LedgerRow> findLedger(Long memberId);

    // ---- 잔액 대사용 집계: 포인트 사용분은 보관 금액 충당으로 잡는다 (16.5 확장) ----

    @Select("""
            SELECT coalesce(sum(CASE kind WHEN 'USE' THEN amount WHEN 'RESTORE' THEN -amount ELSE 0 END), 0)
            FROM point_ledger WHERE (created_at AT TIME ZONE 'Asia/Seoul')::date <= #{date}
            """)
    long pointInUntil(LocalDate date);
}
