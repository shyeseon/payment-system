package com.reservepay.member.mapper;

import com.reservepay.member.model.PayPassword;
import java.time.Instant;
import org.apache.ibatis.annotations.Param;

public interface PayAuthMapper {

    PayPassword findPassword(Long memberId);

    void upsertPassword(@Param("memberId") Long memberId, @Param("hash") String hash);

    /** 실패 횟수 증가, 5회째에 잠금 — 명세 13.5 */
    int increaseFail(Long memberId);

    int resetFail(Long memberId);

    int unlock(Long memberId);

    // ---- 일회용 인증 값 (13.5): DB 저장, 대상·금액에 묶임 ----

    void insertConfirmation(@Param("memberId") Long memberId, @Param("targetType") String targetType,
                            @Param("targetId") Long targetId, @Param("amount") long amount,
                            @Param("tokenHash") String tokenHash, @Param("method") String method,
                            @Param("expiresAt") Instant expiresAt);

    /** 소비: 한 번 쓰면 소멸. 대상·금액이 다르면 0행 */
    int consumeConfirmation(@Param("tokenHash") String tokenHash, @Param("memberId") Long memberId,
                            @Param("targetType") String targetType, @Param("targetId") Long targetId,
                            @Param("amount") long amount);

    int deleteExpiredConfirmations();
}
