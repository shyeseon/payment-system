package com.reservepay.payment.mapper;

import com.reservepay.contracts.PaymentRecords;
import com.reservepay.payment.model.RefundRequest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface RefundMapper {

    Long insert(@Param("orderId") Long orderId, @Param("paymentId") Long paymentId,
                @Param("refundKey") String refundKey, @Param("amount") long amount, @Param("reason") String reason);

    RefundRequest findById(Long id);

    RefundRequest findByKey(@Param("orderId") Long orderId, @Param("refundKey") String refundKey);

    List<RefundRequest> findByOrder(Long orderId);

    int markDone(Long id);

    int markRetryWait(@Param("id") Long id, @Param("nextRetryAt") Instant nextRetryAt);

    int markFailed(Long id);

    /** 첫 시도 중 서버가 멈춰 REQUESTED로 남은 건도 포함 */
    List<RefundRequest> findRetryDue();

    /** 다시 시도하려고 기다리는 환불 수 */
    long countRetryWaiting();

    List<PaymentRecords.Entry> findRefundsDoneOn(LocalDate date);

    long totalRefundedUntil(LocalDate date);
}
