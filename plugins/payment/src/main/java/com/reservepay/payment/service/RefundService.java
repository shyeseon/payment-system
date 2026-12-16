package com.reservepay.payment.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.pg.PgClient.PgResult;
import com.reservepay.contracts.pg.PgClient.PgStatus;
import com.reservepay.payment.mapper.PaymentMapper;
import com.reservepay.payment.mapper.RefundMapper;
import com.reservepay.payment.model.Payment;
import com.reservepay.payment.model.RefundRequest;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 환불: 동기로 한 번, 실패하면 재시도 대기 테이블 — 명세 4.4, 6.8.
 * 재시도 5회(1분→5분→15분→1시간→6시간), 소진 시 수동 확인 큐 — 명세 17.2.
 * 결제를 만든 채널로만 취소를 보낸다.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final Duration[] BACKOFF = {
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15),
            Duration.ofHours(1), Duration.ofHours(6)};

    private final RefundMapper refundMapper;
    private final PaymentMapper paymentMapper;
    private final OperationLog operationLog;
    private final PgRouter pgRouter;
    private final TransactionTemplate transactionTemplate;

    public RefundService(RefundMapper refundMapper, PaymentMapper paymentMapper, OperationLog operationLog,
                         PgRouter pgRouter, TransactionTemplate transactionTemplate) {
        this.refundMapper = refundMapper;
        this.paymentMapper = paymentMapper;
        this.operationLog = operationLog;
        this.pgRouter = pgRouter;
        this.transactionTemplate = transactionTemplate;
    }

    /** 환불 접수(멱등) 후 동기 1회 시도 */
    public RefundRequest requestRefund(Long orderId, Long paymentId, long amount, String reason, String refundKey) {
        Long id;
        try {
            id = refundMapper.insert(orderId, paymentId, refundKey, amount, reason);
        } catch (DuplicateKeyException e) {
            return refundMapper.findByKey(orderId, refundKey); // 같은 키 재요청은 기존 결과 (6.7)
        }
        attempt(refundMapper.findById(id), false);
        return refundMapper.findById(id);
    }

    /** mayHaveLanded: 앞선 시도의 응답을 못 받아 PG에서는 이미 취소됐을 수 있음 → 취소 전에 먼저 조회한다 */
    private void attempt(RefundRequest refund, boolean mayHaveLanded) {
        Payment payment = paymentMapper.findById(refund.paymentId());
        long remaining = payment.remainingCancelable();
        if (mayHaveLanded) {
            PgResult current = pgRouter.call(payment.pgChannel(), pg -> pg.getPayment(payment.pgRef()));
            if (current.amount() == null || current.canceledAmount() == null) {
                retryOrGiveUp(refund);
                return;
            }
            long pgRemaining = current.amount() - current.canceledAmount();
            if (pgRemaining == remaining - refund.amount()) {
                complete(refund, payment);
                return;
            }
            if (pgRemaining != remaining) {
                reject(refund, "PG 잔액 불일치: 내부 " + remaining + " / PG " + pgRemaining);
                return;
            }
        }
        // 멱등키는 시도마다 다르게: 같은 키는 첫 오류 응답을 그대로 돌려준다. 이중 환불은 remaining 검증이 막는다
        PgResult result = pgRouter.call(payment.pgChannel(), pg -> pg.cancel(payment.pgRef(), refund.amount(),
                remaining, refund.reason(), "refund-" + payment.paymentKey() + "-" + refund.id() + "-" + refund.retryCount()));
        if (result.status() == PgStatus.CANCELED || result.status() == PgStatus.PARTIAL_CANCELED) {
            complete(refund, payment);
        } else if (result.status() == PgStatus.FAILED || result.status() == PgStatus.NOT_FOUND) {
            reject(refund, "PG 취소 거절: " + result.raw()); // 업무 거절은 재시도하지 않음 (9.3)
        } else {
            retryOrGiveUp(refund);
        }
    }

    private void complete(RefundRequest refund, Payment payment) {
        transactionTemplate.executeWithoutResult(tx -> {
            if (refundMapper.markDone(refund.id()) > 0) {
                paymentMapper.applyCancel(payment.id(), refund.amount());
                operationLog.history(refund.orderId(), payment.id(), "REFUND_DONE",
                        null, null, "SYSTEM", refund.reason() + " " + refund.amount() + "원");
            }
        });
    }

    private void reject(RefundRequest refund, String reason) {
        if (refundMapper.markFailed(refund.id()) > 0) {
            operationLog.review("REFUND_REJECTED", "REFUND", refund.id(), reason);
        }
    }

    private void retryOrGiveUp(RefundRequest refund) {
        if (refund.retryCount() < BACKOFF.length) {
            refundMapper.markRetryWait(refund.id(), Instant.now().plus(BACKOFF[refund.retryCount()]));
        } else if (refundMapper.markFailed(refund.id()) > 0) {
            operationLog.review("REFUND_EXHAUSTED", "REFUND", refund.id(),
                    "환불 재시도 소진: 주문 " + refund.orderId() + " 금액 " + refund.amount());
        }
    }

    /** 재시도 대기 작업 (17.2) */
    @Scheduled(fixedDelay = 60_000)
    public void retryDue() {
        for (RefundRequest refund : refundMapper.findRetryDue()) {
            try {
                attempt(refund, true);
            } catch (Exception e) {
                log.error("refund retry failed refundId={}", refund.id(), e);
            }
        }
    }
}
