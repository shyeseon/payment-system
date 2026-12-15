package com.reservepay.member;

import java.time.Instant;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface PayAuthMapper {

    record PayPassword(Long memberId, String passwordHash, Integer failCount, Boolean locked,
                       java.time.Instant updatedAt) {}

    @Select("SELECT * FROM pay_password WHERE member_id = #{memberId}")
    PayPassword findPassword(Long memberId);

    @Insert("""
            INSERT INTO pay_password(member_id, password_hash) VALUES (#{memberId}, #{hash})
            ON CONFLICT (member_id) DO UPDATE SET password_hash = #{hash}, fail_count = 0, locked = false,
                updated_at = now()
            """)
    void upsertPassword(@Param("memberId") Long memberId, @Param("hash") String hash);

    /** 실패 횟수 증가, 5회째에 잠금 — 설계서 13.5 */
    @Update("""
            UPDATE pay_password SET fail_count = fail_count + 1, locked = (fail_count + 1 >= 5), updated_at = now()
            WHERE member_id = #{memberId}
            """)
    int increaseFail(Long memberId);

    @Update("UPDATE pay_password SET fail_count = 0, updated_at = now() WHERE member_id = #{memberId}")
    int resetFail(Long memberId);

    @Update("UPDATE pay_password SET fail_count = 0, locked = false, updated_at = now() WHERE member_id = #{memberId}")
    int unlock(Long memberId);

    // ---- 일회용 인증 값 (13.5): DB 저장, 대상·금액에 묶임 ----

    @Insert("""
            INSERT INTO payment_confirmation(member_id, target_type, target_id, amount, token_hash, method, expires_at)
            VALUES (#{memberId}, #{targetType}, #{targetId}, #{amount}, #{tokenHash}, #{method}, #{expiresAt})
            """)
    void insertConfirmation(@Param("memberId") Long memberId, @Param("targetType") String targetType,
                            @Param("targetId") Long targetId, @Param("amount") long amount,
                            @Param("tokenHash") String tokenHash, @Param("method") String method,
                            @Param("expiresAt") Instant expiresAt);

    /** 소비: 한 번 쓰면 소멸. 대상·금액이 다르면 0행 */
    @Update("""
            UPDATE payment_confirmation SET used = true
            WHERE token_hash = #{tokenHash} AND member_id = #{memberId} AND target_type = #{targetType}
              AND target_id = #{targetId} AND amount = #{amount} AND used = false AND expires_at > now()
            """)
    int consumeConfirmation(@Param("tokenHash") String tokenHash, @Param("memberId") Long memberId,
                            @Param("targetType") String targetType, @Param("targetId") Long targetId,
                            @Param("amount") long amount);

    @Delete("DELETE FROM payment_confirmation WHERE expires_at < now() - interval '1 day'")
    int deleteExpiredConfirmations();
}
