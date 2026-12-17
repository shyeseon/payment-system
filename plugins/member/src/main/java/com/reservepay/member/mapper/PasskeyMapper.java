package com.reservepay.member.mapper;

import com.reservepay.member.model.Passkey;
import com.reservepay.member.model.PasskeyChallenge;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PasskeyMapper {

    Long insert(@Param("memberId") Long memberId, @Param("credentialId") String credentialId,
                @Param("publicKey") String publicKey, @Param("algorithm") int algorithm,
                @Param("signCount") long signCount, @Param("label") String label);

    List<Passkey> findByMember(Long memberId);

    int delete(@Param("id") Long id, @Param("memberId") Long memberId);

    /** 서명 횟수가 늘었을 때만 반영. 횟수를 세지 않는 인증기는 항상 0을 보낸다 */
    int recordUse(@Param("id") Long id, @Param("signCount") long signCount);

    void insertChallenge(@Param("memberId") Long memberId, @Param("purpose") String purpose,
                         @Param("targetType") String targetType, @Param("targetId") Long targetId,
                         @Param("amount") Long amount, @Param("challengeHash") String challengeHash,
                         @Param("expiresAt") Instant expiresAt);

    /** 소비: 한 번 쓰면 소멸. 없거나 만료됐거나 남의 것이면 null */
    PasskeyChallenge consumeChallenge(@Param("challengeHash") String challengeHash, @Param("memberId") Long memberId,
                                      @Param("purpose") String purpose);

    int deleteExpiredChallenges();
}
