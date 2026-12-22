package com.reservepay.payment.mapper;

import com.reservepay.contracts.PaymentRecords;
import com.reservepay.payment.model.Payment;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PaymentMapper {

    Long insert(@Param("paymentKey") String paymentKey, @Param("orderId") Long orderId,
                @Param("method") String method, @Param("amount") long amount, @Param("pgChannel") String pgChannel,
                @Param("maxInstallmentMonths") int maxInstallmentMonths);

    /**
     * 자동결제(식사비): 청구 전에 `확인 중`으로 먼저 기록한다.
     * 청구 도중 서버가 멈추거나 응답을 못 받아도 이 결제 ID로 PG에 조회할 수 있다 — 명세 5.3, 5.4
     */
    Long insertMealCharging(@Param("paymentKey") String paymentKey, @Param("orderId") Long orderId,
                            @Param("amount") long amount, @Param("pgChannel") String pgChannel,
                            @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    Payment findByKey(String paymentKey);

    Payment findById(Long id);

    List<Payment> findByOrderId(Long orderId);

    /** 승인 요청 직전 기록: PG 결제 키를 남기고 `확인 중`으로 바꿔 좌석 만료와 겹치지 않게 한다 */
    int startConfirm(@Param("id") Long id, @Param("pgPaymentKey") String pgPaymentKey,
                     @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    /** 좌석 선점 만료: 승인 요청이 시작된 결제(`확인 중`)는 건드리지 않음 (4.5) */
    int expirePending(Long id);

    /** 웹훅 수신 시 재조회를 앞당김 (4.5) */
    int requeryNow(Long id);

    /** 결제 확정: 결제 ID와 상태 조건부 UPDATE — 명세 6.7 */
    int markApproved(@Param("id") Long id, @Param("pgPaymentKey") String pgPaymentKey, @Param("pgTxId") String pgTxId,
                     @Param("captureDate") LocalDate captureDate, @Param("installmentMonths") Integer installmentMonths,
                     @Param("raw") String raw);

    int markFailed(@Param("id") Long id, @Param("raw") String raw);

    /** 확인 중 진입/연장: 사유, 기한, 다음 재조회 시각 기록 — 명세 4.5, 17.2 */
    int markConfirming(@Param("id") Long id, @Param("reason") String reason,
                       @Param("deadline") Instant deadline, @Param("nextRequeryAt") Instant nextRequeryAt);

    /** 수동 확인 큐로 넘어간 건은 재조회 대상에서 제외 (기한 소진) */
    int stopRequery(Long id);

    /** 취소 반영: 남은 취소 가능 금액 조건부 차감 — 명세 13.3 */
    int applyCancel(@Param("id") Long id, @Param("amount") long amount);

    List<Payment> findRequeryDue(String kind);

    /** `확인 중`인 결제 수. delayedOnly면 첫 확인에서 결과를 얻지 못해 다시 조회하고 있는 건만 */
    long countConfirming(@Param("delayedOnly") boolean delayedOnly);

    // ---- 정산/잔액용 집계 ----

    List<PaymentRecords.Entry> findApprovedOn(LocalDate date);

    long totalApprovedUntil(LocalDate date);
}
