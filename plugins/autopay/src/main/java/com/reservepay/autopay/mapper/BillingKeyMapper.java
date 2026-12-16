package com.reservepay.autopay.mapper;

import com.reservepay.autopay.model.BillingKey;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface BillingKeyMapper {

    Long insert(@Param("memberId") Long memberId, @Param("pgChannel") String pgChannel,
                @Param("enc") String enc, @Param("cardLabel") String cardLabel);

    BillingKey findActive(Long memberId);

    List<BillingKey> findByMember(Long memberId);

    /** 실패한 카드 표시: 카드를 바꾸기 전까지 자동결제를 막는다 — 명세 5.3 */
    int block(@Param("id") Long id, @Param("reason") String reason);

    int delete(@Param("id") Long id, @Param("memberId") Long memberId);
}
