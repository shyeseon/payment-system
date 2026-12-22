package com.reservepay.member.mapper;

import com.reservepay.member.model.Member;
import java.time.Instant;
import org.apache.ibatis.annotations.Param;

public interface MemberMapper {

    Long insert(@Param("email") String email, @Param("passwordHash") String passwordHash,
                @Param("name") String name, @Param("role") String role);

    Member findByEmail(String email);

    Member findById(Long id);

    /** PG에 넘기는 구매자 식별 키. 회원 ID처럼 유추 가능한 값은 쓰지 않는다 */
    String findCustomerKey(Long id);

    long count();

    // ---- auth_token ----

    Long insertToken(@Param("memberId") Long memberId, @Param("tokenHash") String tokenHash,
                     @Param("kind") String kind, @Param("expiresAt") Instant expiresAt);

    Member findMemberByToken(@Param("tokenHash") String tokenHash, @Param("kind") String kind);

    int deleteToken(String tokenHash);

    int deleteTokensOfMember(Long memberId);

    int deleteExpiredTokens();

    // ---- login_failure ----

    /** 트랜잭션이 끝날 때까지 같은 계정의 로그인 시도를 기다리게 한다 */
    String lockLogin(String email);

    void insertLoginFailure(String email);

    int countLoginFailures(@Param("email") String email, @Param("since") Instant since);

    int deleteLoginFailuresBefore(Instant before);
}
