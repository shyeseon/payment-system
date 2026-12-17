package com.reservepay.pgfake.mapper;

import com.reservepay.pgfake.model.FakeBillingKey;
import com.reservepay.pgfake.model.FakePgPayment;
import org.apache.ibatis.annotations.Param;

public interface FakePgMapper {

    Long authenticate(@Param("pgChannel") String pgChannel, @Param("pgTxId") String pgTxId,
                 @Param("paymentKey") String paymentKey, @Param("amount") long amount,
                 @Param("installmentMonths") int installmentMonths);

    int confirm(String paymentKey);

    FakePgPayment findByPaymentKey(String paymentKey);

    /** 부분/전체 취소: 취소 가능액을 넘으면 0행 */
    int cancel(@Param("paymentKey") String paymentKey, @Param("cancelAmount") long cancelAmount);

    // ---- 빌링키 장부 (2단계) ----

    Long insertBillingKey(@Param("billingKey") String billingKey, @Param("cardLabel") String cardLabel,
                          @Param("alwaysDecline") boolean alwaysDecline);

    FakeBillingKey findBillingKey(String billingKey);
}
