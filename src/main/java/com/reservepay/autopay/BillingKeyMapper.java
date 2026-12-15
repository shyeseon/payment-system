package com.reservepay.autopay;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface BillingKeyMapper {

    record BillingKey(Long id, Long memberId, String pgChannel, String billingKeyEnc, String cardLabel,
                      String status, String blockReason, java.time.Instant createdAt) {}

    @Select("""
            INSERT INTO billing_key(member_id, pg_channel, billing_key_enc, card_label)
            VALUES (#{memberId}, #{pgChannel}, #{enc}, #{cardLabel}) RETURNING id
            """)
    Long insert(@Param("memberId") Long memberId, @Param("pgChannel") String pgChannel,
                @Param("enc") String enc, @Param("cardLabel") String cardLabel);

    @Select("SELECT * FROM billing_key WHERE member_id = #{memberId} AND status = 'ACTIVE'")
    BillingKey findActive(Long memberId);

    @Select("SELECT * FROM billing_key WHERE member_id = #{memberId} AND status <> 'DELETED' ORDER BY id DESC")
    List<BillingKey> findByMember(Long memberId);

    /** 실패한 카드 표시: 카드를 바꾸기 전까지 자동결제를 막는다 — 설계서 5.3 */
    @Update("UPDATE billing_key SET status = 'BLOCKED', block_reason = #{reason} WHERE id = #{id} AND status = 'ACTIVE'")
    int block(@Param("id") Long id, @Param("reason") String reason);

    @Update("UPDATE billing_key SET status = 'DELETED' WHERE id = #{id} AND member_id = #{memberId} AND status <> 'DELETED'")
    int delete(@Param("id") Long id, @Param("memberId") Long memberId);
}
