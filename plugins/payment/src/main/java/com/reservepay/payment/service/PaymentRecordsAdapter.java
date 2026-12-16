package com.reservepay.payment.service;

import com.reservepay.contracts.PaymentRecords;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.mapper.RefundMapper;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;

/** 정산 플러그인에 대사용 기록을 제공한다 */
@Component
public class PaymentRecordsAdapter implements PaymentRecords {

    private final PaymentMapper paymentMapper;
    private final RefundMapper refundMapper;

    public PaymentRecordsAdapter(PaymentMapper paymentMapper, RefundMapper refundMapper) {
        this.paymentMapper = paymentMapper;
        this.refundMapper = refundMapper;
    }

    @Override
    public List<PaymentRecords.Entry> approvedOn(LocalDate date) {
        return paymentMapper.findApprovedOn(date);
    }

    @Override
    public List<PaymentRecords.Entry> refundedOn(LocalDate date) {
        return refundMapper.findRefundsDoneOn(date);
    }

    @Override
    public long totalApprovedUntil(LocalDate date) {
        return paymentMapper.totalApprovedUntil(date);
    }

    @Override
    public long totalRefundedUntil(LocalDate date) {
        return refundMapper.totalRefundedUntil(date);
    }
}
