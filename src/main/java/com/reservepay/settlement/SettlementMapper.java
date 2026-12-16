package com.reservepay.settlement;

import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SettlementMapper {

    record Ledger(Long id, Long restaurantId, Long orderId, Long paymentId, String entryType,
                  Long grossAmount, Long feeAmount, Long netAmount, LocalDate eventDate, LocalDate dueDate,
                  String status, Long payoutId, java.time.Instant createdAt) {}

    @Select("""
            INSERT INTO settlement_ledger(restaurant_id, order_id, payment_id, entry_type, gross_amount,
                                          fee_amount, net_amount, event_date, due_date, status)
            VALUES (#{restaurantId}, #{orderId}, #{paymentId}, #{entryType}, #{gross}, #{fee}, #{net},
                    #{eventDate}, #{dueDate}, 'PENDING')
            RETURNING id
            """)
    Long insertLedger(@Param("restaurantId") Long restaurantId, @Param("orderId") Long orderId,
                      @Param("paymentId") Long paymentId, @Param("entryType") String entryType,
                      @Param("gross") long gross, @Param("fee") long fee, @Param("net") long net,
                      @Param("eventDate") LocalDate eventDate, @Param("dueDate") LocalDate dueDate);

    @Select("SELECT * FROM settlement_ledger WHERE restaurant_id = #{restaurantId} AND event_date >= #{from} AND event_date <= #{to} ORDER BY event_date")
    List<Ledger> findLedgers(@Param("restaurantId") Long restaurantId,
                             @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Select("SELECT * FROM settlement_ledger WHERE status = 'PENDING' AND due_date <= #{date} ORDER BY restaurant_id, id")
    List<Ledger> findDuePending(LocalDate date);

    @Update("""
            <script>
            UPDATE settlement_ledger SET status = 'PAID', payout_id = #{payoutId}
            WHERE status = 'PENDING' AND id IN
            <foreach item="id" collection="ids" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    int markLedgersPaid(@Param("ids") List<Long> ids, @Param("payoutId") Long payoutId);

    /** 대사 불일치 등 해당 건 정산 보류 — 설계서 9.5, 16.2 #9 */
    @Update("UPDATE settlement_ledger SET status = 'HOLD' WHERE payment_id = #{paymentId} AND status = 'PENDING'")
    int holdByPayment(Long paymentId);

    @Update("UPDATE settlement_ledger SET status = 'PENDING' WHERE id = #{id} AND status = 'HOLD'")
    int unhold(Long id);

    @Update("DELETE FROM settlement_ledger WHERE order_id = #{orderId} AND status = 'PENDING'")
    int deletePendingByOrder(Long orderId);

    @Update("DELETE FROM settlement_ledger WHERE order_id = #{orderId} AND entry_type = #{entryType} AND status = 'PENDING'")
    int deletePendingByOrderAndType(@Param("orderId") Long orderId, @Param("entryType") String entryType);

    // ---- 지급 (16.4) ----

    @Select("""
            INSERT INTO payout(restaurant_id, payout_date, amount, status, fail_reason)
            VALUES (#{restaurantId}, #{payoutDate}, #{amount}, #{status}, #{failReason})
            RETURNING id
            """)
    Long insertPayout(@Param("restaurantId") Long restaurantId, @Param("payoutDate") LocalDate payoutDate,
                      @Param("amount") long amount, @Param("status") String status,
                      @Param("failReason") String failReason);

    record Payout(Long id, Long restaurantId, LocalDate payoutDate, Long amount, String status,
                  String failReason, java.time.Instant createdAt) {}

    @Select("SELECT * FROM payout WHERE payout_date = #{date} ORDER BY id")
    List<Payout> findPayoutsOn(LocalDate date);

    @Select("SELECT * FROM payout WHERE restaurant_id = #{restaurantId} ORDER BY id DESC LIMIT 100")
    List<Payout> findPayoutsByRestaurant(Long restaurantId);

    // ---- 대사 (16.3) ----

    record PgRecord(Long id, String pgChannel, String recordType, String pgTxId, String paymentKey,
                    Long amount, LocalDate settledDate) {}

    @Select("SELECT id, pg_channel, record_type, pg_tx_id, payment_key, amount, settled_date FROM pg_settlement_record WHERE settled_date = #{date} AND record_type = #{type}")
    List<PgRecord> findPgRecords(@Param("date") LocalDate date, @Param("type") String type);

    @Update("DELETE FROM pg_settlement_record WHERE pg_channel = #{channel} AND settled_date = #{date}")
    int deletePgRecords(@Param("channel") String channel, @Param("date") LocalDate date);

    @Update("""
            INSERT INTO pg_settlement_record(pg_channel, record_type, pg_tx_id, payment_key, amount, settled_date)
            VALUES (#{channel}, #{type}, #{pgTxId}, #{paymentKey}, #{amount}, #{date})
            """)
    int insertPgRecord(@Param("channel") String channel, @Param("type") String type, @Param("pgTxId") String pgTxId,
                       @Param("paymentKey") String paymentKey, @Param("amount") long amount, @Param("date") LocalDate date);

    @Select("""
            INSERT INTO recon_result(recon_date, record_type, payment_key, pg_tx_id, status, detail)
            VALUES (#{reconDate}, #{recordType}, #{paymentKey}, #{pgTxId}, #{status}, #{detail})
            RETURNING id
            """)
    Long insertReconResult(@Param("reconDate") LocalDate reconDate, @Param("recordType") String recordType,
                           @Param("paymentKey") String paymentKey, @Param("pgTxId") String pgTxId,
                           @Param("status") String status, @Param("detail") String detail);

    record ReconResult(Long id, LocalDate reconDate, String recordType, String paymentKey, String pgTxId,
                       String status, String detail, Boolean resolved, java.time.Instant createdAt) {}

    @Select("SELECT * FROM recon_result WHERE recon_date = #{date} ORDER BY id")
    List<ReconResult> findReconResults(LocalDate date);

    @Update("DELETE FROM recon_result WHERE recon_date = #{date}")
    int deleteReconResults(LocalDate date);

    // ---- 보관 금액 잔액 대사 (16.5) ----

    @Select("SELECT coalesce(sum(amount),0) FROM payment WHERE capture_date <= #{date} AND status IN ('APPROVED','PARTIAL_CANCELED','CANCELED')")
    long totalPaidInUntil(LocalDate date);

    @Select("SELECT coalesce(sum(amount),0) FROM refund_request WHERE status = 'DONE' AND (done_at AT TIME ZONE 'Asia/Seoul')::date <= #{date}")
    long totalRefundedUntil(LocalDate date);

    @Select("SELECT coalesce(sum(amount),0) FROM payout WHERE status = 'DONE' AND payout_date <= #{date}")
    long totalPaidOutUntil(LocalDate date);

    @Select("""
            SELECT coalesce(sum(l.fee_amount),0) FROM settlement_ledger l JOIN payout p ON p.id = l.payout_id
            WHERE l.status = 'PAID' AND p.status = 'DONE' AND p.payout_date <= #{date}
            """)
    long totalFeeOutUntil(LocalDate date);

    @Select("SELECT coalesce(sum(amount),0) FROM payout WHERE status = 'DONE' AND payout_date = #{date}")
    long paidOutOn(LocalDate date);

    @Select("""
            SELECT coalesce(sum(l.fee_amount),0) FROM settlement_ledger l JOIN payout p ON p.id = l.payout_id
            WHERE l.status = 'PAID' AND p.status = 'DONE' AND p.payout_date = #{date}
            """)
    long feeOutOn(LocalDate date);

    record DailyBalance(Long id, LocalDate balanceDate, Long prevBalance, Long paidIn, Long refunded,
                        Long pointIn, Long paidOut, Long feeOut, Long expectedBalance, Long actualBalance,
                        Boolean matched, java.time.Instant createdAt) {}

    @Select("""
            INSERT INTO daily_balance(balance_date, prev_balance, paid_in, refunded, point_in, paid_out, fee_out,
                                      expected_balance, actual_balance, matched)
            VALUES (#{date}, #{prev}, #{paidIn}, #{refunded}, #{pointIn}, #{paidOut}, #{feeOut}, #{expected}, #{actual}, #{matched})
            ON CONFLICT (balance_date) DO UPDATE SET prev_balance = #{prev}, paid_in = #{paidIn},
                refunded = #{refunded}, point_in = #{pointIn}, paid_out = #{paidOut}, fee_out = #{feeOut},
                expected_balance = #{expected}, actual_balance = #{actual}, matched = #{matched}
            RETURNING id
            """)
    Long upsertDailyBalance(@Param("date") LocalDate date, @Param("prev") long prev, @Param("paidIn") long paidIn,
                            @Param("refunded") long refunded, @Param("pointIn") long pointIn,
                            @Param("paidOut") long paidOut,
                            @Param("feeOut") long feeOut, @Param("expected") long expected,
                            @Param("actual") long actual, @Param("matched") boolean matched);

    @Select("SELECT * FROM daily_balance WHERE balance_date = #{date}")
    DailyBalance findDailyBalance(LocalDate date);

    // ---- 월 집계 (16.6) ----

    record MonthlyRow(Long restaurantId, String entryType, Long grossSum, Long feeSum, Long netSum, Long entryCount) {}

    @Select("""
            SELECT restaurant_id, entry_type, sum(gross_amount) AS gross_sum, sum(fee_amount) AS fee_sum,
                   sum(net_amount) AS net_sum, count(*) AS entry_count
            FROM settlement_ledger
            WHERE event_date >= #{from} AND event_date <= #{to}
            GROUP BY restaurant_id, entry_type ORDER BY restaurant_id, entry_type
            """)
    List<MonthlyRow> monthlyAggregate(@Param("from") LocalDate from, @Param("to") LocalDate to);

    // ---- 데모용 불일치 주입 (16.3: 목 데이터에 불일치를 심음) ----

    @Update("""
            UPDATE pg_settlement_record SET amount = amount + 100
            WHERE id = (SELECT id FROM pg_settlement_record WHERE settled_date = #{date} AND record_type = 'PAYMENT' ORDER BY id LIMIT 1)
            """)
    int injectAmountMismatch(LocalDate date);

    @Update("""
            DELETE FROM pg_settlement_record
            WHERE id = (SELECT id FROM pg_settlement_record WHERE settled_date = #{date} AND record_type = 'CANCEL' ORDER BY id LIMIT 1)
            """)
    int injectCancelMissing(LocalDate date);

    @Select("""
            INSERT INTO pg_settlement_record(pg_channel, record_type, pg_tx_id, payment_key, amount, settled_date)
            VALUES ('FAKE_A', 'PAYMENT', 'BOGUS' || floor(random()*1e9)::text, NULL, 99999, #{date}) RETURNING id
            """)
    Long injectOnlyPg(LocalDate date);
}
