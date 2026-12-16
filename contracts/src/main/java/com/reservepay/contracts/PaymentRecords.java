package com.reservepay.contracts;

import java.time.LocalDate;
import java.util.List;

/** 결제 플러그인이 제공. 대사와 잔액 계산에 쓰는 결제·환불 기록 (날짜는 한국 시간) */
public interface PaymentRecords {

    /** 매입 기준일이 그날인 결제 */
    List<Entry> approvedOn(LocalDate date);

    /** 그날 완료된 환불 */
    List<Entry> refundedOn(LocalDate date);

    long totalApprovedUntil(LocalDate date);

    long totalRefundedUntil(LocalDate date);

    record Entry(Long paymentId, String paymentKey, String pgTxId, Long amount) {}
}
