package com.reservepay.member;

import java.time.Instant;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MemberMapper {

    @Select("INSERT INTO member(email, password_hash, name, role) VALUES (#{email}, #{passwordHash}, #{name}, #{role}) RETURNING id")
    Long insert(@Param("email") String email, @Param("passwordHash") String passwordHash,
                @Param("name") String name, @Param("role") String role);

    @Select("SELECT * FROM member WHERE email = #{email}")
    Member findByEmail(String email);

    @Select("SELECT * FROM member WHERE id = #{id}")
    Member findById(Long id);

    /** PG에 넘기는 구매자 식별 키. 회원 ID처럼 유추 가능한 값은 쓰지 않는다 */
    @Select("SELECT customer_key FROM member WHERE id = #{id}")
    String findCustomerKey(Long id);

    @Select("SELECT count(*) FROM member")
    long count();

    // ---- auth_token ----

    @Select("INSERT INTO auth_token(member_id, token_hash, kind, expires_at) VALUES (#{memberId}, #{tokenHash}, #{kind}, #{expiresAt}) RETURNING id")
    Long insertToken(@Param("memberId") Long memberId, @Param("tokenHash") String tokenHash,
                     @Param("kind") String kind, @Param("expiresAt") Instant expiresAt);

    @Select("""
            SELECT m.* FROM auth_token t JOIN member m ON m.id = t.member_id
            WHERE t.token_hash = #{tokenHash} AND t.kind = #{kind} AND t.expires_at > now()
            """)
    Member findMemberByToken(@Param("tokenHash") String tokenHash, @Param("kind") String kind);

    @Delete("DELETE FROM auth_token WHERE token_hash = #{tokenHash}")
    int deleteToken(String tokenHash);

    @Delete("DELETE FROM auth_token WHERE member_id = #{memberId}")
    int deleteTokensOfMember(Long memberId);

    @Delete("DELETE FROM auth_token WHERE expires_at < now()")
    int deleteExpiredTokens();
}
