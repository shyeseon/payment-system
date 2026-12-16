package com.reservepay.autopay.mapper;

import com.reservepay.autopay.model.AutoPayRequest;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface AutoPayMapper {

    Long insert(@Param("orderId") Long orderId, @Param("restaurantId") Long restaurantId,
                @Param("memberId") Long memberId, @Param("amount") long amount,
                @Param("billingKeyId") Long billingKeyId, @Param("expiresAt") Instant expiresAt);

    AutoPayRequest findById(Long id);

    List<AutoPayRequest> findByMember(Long memberId);

    List<AutoPayRequest> findByRestaurant(Long restaurantId);

    /** 상태 전이: 조건부 UPDATE — 중복 승인·중복 청구 방지 */
    int transition(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    /** 승인 → 청구 중. 포인트·카드 금액과 결제 행을 함께 기록해 서버가 멈춰도 이어서 처리할 수 있게 한다 (5.4) */
    int startCharge(@Param("id") Long id, @Param("pointAmount") long pointAmount,
                    @Param("cardAmount") long cardAmount, @Param("paymentId") Long paymentId,
                    @Param("billingKeyId") Long billingKeyId);

    AutoPayRequest findByPaymentId(Long paymentId);

    int markFailed(@Param("id") Long id, @Param("reason") String reason);

    /** 5분 안에 응답 없으면 만료 — 명세 5.3 */
    List<AutoPayRequest> expireDue();
}
