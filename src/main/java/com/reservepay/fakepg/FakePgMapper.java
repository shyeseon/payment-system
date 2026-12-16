package com.reservepay.fakepg;

import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FakePgMapper {

    record FakePgPayment(Long id, String pgChannel, String pgTxId, String paymentKey,
                         Long amount, Long canceledAmount, String status, java.time.Instant approvedAt) {}

    @Select("""
            INSERT INTO fake_pg_payment(pg_channel, pg_tx_id, payment_key, amount, status)
            VALUES (#{pgChannel}, #{pgTxId}, #{paymentKey}, #{amount}, 'IN_PROGRESS') RETURNING id
            """)
    Long authenticate(@Param("pgChannel") String pgChannel, @Param("pgTxId") String pgTxId,
                 @Param("paymentKey") String paymentKey, @Param("amount") long amount);

    @Update("UPDATE fake_pg_payment SET status = 'APPROVED', approved_at = now() WHERE payment_key = #{paymentKey} AND status = 'IN_PROGRESS'")
    int confirm(String paymentKey);

    @Select("SELECT * FROM fake_pg_payment WHERE payment_key = #{paymentKey}")
    FakePgPayment findByPaymentKey(String paymentKey);

    /** 부분/전체 취소: 취소 가능액을 넘으면 0행 */
    @Update("""
            UPDATE fake_pg_payment
            SET canceled_amount = canceled_amount + #{cancelAmount},
                status = CASE WHEN canceled_amount + #{cancelAmount} >= amount THEN 'CANCELED' ELSE 'PARTIAL_CANCELED' END
            WHERE payment_key = #{paymentKey} AND status IN ('APPROVED','PARTIAL_CANCELED')
              AND canceled_amount + #{cancelAmount} <= amount
            """)
    int cancel(@Param("paymentKey") String paymentKey, @Param("cancelAmount") long cancelAmount);

    // ---- 빌링키 장부 (2단계) ----

    record FakeBillingKey(Long id, String billingKey, String cardLabel, Boolean alwaysDecline, String status) {}

    @Select("""
            INSERT INTO fake_pg_billing_key(billing_key, card_label, always_decline)
            VALUES (#{billingKey}, #{cardLabel}, #{alwaysDecline}) RETURNING id
            """)
    Long insertBillingKey(@Param("billingKey") String billingKey, @Param("cardLabel") String cardLabel,
                          @Param("alwaysDecline") boolean alwaysDecline);

    @Select("SELECT * FROM fake_pg_billing_key WHERE billing_key = #{billingKey}")
    FakeBillingKey findBillingKey(String billingKey);

    /** 가짜 PG가 정산 내역을 만든다 — 설계서 9.4, 16.3 */
    @Select("""
            INSERT INTO pg_settlement_record(pg_channel, record_type, pg_tx_id, payment_key, amount, settled_date)
            VALUES (#{pgChannel}, #{recordType}, #{pgTxId}, #{paymentKey}, #{amount}, #{settledDate}) RETURNING id
            """)
    Long insertSettlementRecord(@Param("pgChannel") String pgChannel, @Param("recordType") String recordType,
                                @Param("pgTxId") String pgTxId, @Param("paymentKey") String paymentKey,
                                @Param("amount") long amount, @Param("settledDate") LocalDate settledDate);
}
