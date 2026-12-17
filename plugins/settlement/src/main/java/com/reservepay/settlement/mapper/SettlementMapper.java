package com.reservepay.settlement.mapper;

import com.reservepay.settlement.model.DailyBalance;
import com.reservepay.settlement.model.Ledger;
import com.reservepay.settlement.model.MonthlyRow;
import com.reservepay.settlement.model.Payout;
import com.reservepay.settlement.model.PgRecord;
import com.reservepay.settlement.model.ReconResult;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface SettlementMapper {

    Long insertLedger(@Param("restaurantId") Long restaurantId, @Param("orderId") Long orderId,
                      @Param("paymentId") Long paymentId, @Param("entryType") String entryType,
                      @Param("gross") long gross, @Param("fee") long fee, @Param("net") long net,
                      @Param("eventDate") LocalDate eventDate, @Param("dueDate") LocalDate dueDate);

    List<Ledger> findLedgers(@Param("restaurantId") Long restaurantId,
                             @Param("from") LocalDate from, @Param("to") LocalDate to);

    List<Ledger> findDuePending(LocalDate date);

    int markLedgersPaid(@Param("ids") List<Long> ids, @Param("payoutId") Long payoutId);

    /** 대사 불일치 등 해당 건 정산 보류 — 명세 9.5, 16.2 #9 */
    int holdByPayment(Long paymentId);

    /** 보류 해제. 다음 지급 실행에서 지급된다 */
    int unhold(Long id);

    List<Ledger> findHeld();

    int deletePendingByOrderAndType(@Param("orderId") Long orderId, @Param("entryType") String entryType);

    // ---- 지급 (16.4) ----

    Long insertPayout(@Param("restaurantId") Long restaurantId, @Param("payoutDate") LocalDate payoutDate,
                      @Param("amount") long amount, @Param("status") String status,
                      @Param("failReason") String failReason);

    /** 없으면 null */
    Payout findPayout(Long id);

    List<Ledger> findLedgersByPayout(Long payoutId);

    List<Payout> findPayoutsOn(LocalDate date);

    List<Payout> findPayoutsByRestaurant(Long restaurantId);

    // ---- 대사 (16.3) ----

    List<PgRecord> findPgRecords(@Param("date") LocalDate date, @Param("type") String type);

    int deletePgRecords(@Param("channel") String channel, @Param("date") LocalDate date);

    int insertPgRecord(@Param("channel") String channel, @Param("type") String type, @Param("pgTxId") String pgTxId,
                       @Param("paymentKey") String paymentKey, @Param("amount") long amount, @Param("date") LocalDate date);

    Long insertReconResult(@Param("reconDate") LocalDate reconDate, @Param("recordType") String recordType,
                           @Param("paymentKey") String paymentKey, @Param("pgTxId") String pgTxId,
                           @Param("status") String status, @Param("detail") String detail);

    List<ReconResult> findReconResults(LocalDate date);

    int deleteReconResults(LocalDate date);

    // ---- 보관 금액 잔액 대사 (16.5) ----

    /** PG가 알려 준 그날의 결제 − 취소 */
    long pgNetOn(LocalDate date);

    long totalPaidOutUntil(LocalDate date);

    long totalFeeOutUntil(LocalDate date);

    long paidOutOn(LocalDate date);

    long feeOutOn(LocalDate date);

    Long upsertDailyBalance(@Param("date") LocalDate date, @Param("prev") long prev, @Param("paidIn") long paidIn,
                            @Param("refunded") long refunded, @Param("pointIn") long pointIn,
                            @Param("paidOut") long paidOut,
                            @Param("feeOut") long feeOut, @Param("expected") long expected,
                            @Param("actual") long actual, @Param("matched") boolean matched);

    DailyBalance findDailyBalance(LocalDate date);

    // ---- 월 집계 (16.6) ----

    List<MonthlyRow> monthlyAggregate(@Param("from") LocalDate from, @Param("to") LocalDate to);

    // ---- 데모용 불일치 주입 (16.3: 목 데이터에 불일치를 심음) ----

    int injectAmountMismatch(LocalDate date);

    int injectCancelMissing(LocalDate date);

    Long injectOnlyPg(LocalDate date);
}
