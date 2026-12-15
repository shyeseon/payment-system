package com.reservepay.payment;

import com.reservepay.support.SupportMapper;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * 환불: 동기로 한 번, 실패하면 재시도 대기 테이블 — 설계서 4.4, 6.8.
 * 재시도 5회(1분→5분→15분→1시간→6시간), 소진 시 수동 확인 큐 — 설계서 17.2.
 */
@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final Duration[] BACKOFF = {
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15),
            Duration.ofHours(1), Duration.ofHours(6)};
    private static final int MAX_RETRY = 5;

    private final RefundMapper refundMapper;
    private final PaymentMapper paymentMapper;
    private final SupportMapper supportMapper;
    private final PgClient pgClient;

    public RefundService(RefundMapper refundMapper, PaymentMapper paymentMapper,
                         SupportMapper supportMapper, PgClient pgClient) {
        this.refundMapper = refundMapper;
        this.paymentMapper = paymentMapper;
        this.supportMapper = supportMapper;
        this.pgClient = pgClient;
    }

    /** 환불 접수(멱등) 후 동기 1회 시도 */
    public RefundRequest requestRefund(Long orderId, Long paymentId, long amount, String reason, String refundKey) {
        Long id;
        try {
            id = refundMapper.insert(orderId, paymentId, refundKey, amount, reason);
        } catch (DuplicateKeyException e) {
            return refundMapper.findByKey(orderId, refundKey); // 같은 키 재요청은 기존 결과 (6.7)
        }
        attempt(refundMapper.findById(id));
        return refundMapper.findById(id);
    }

    public void attempt(RefundRequest refund) {
        if (refund.retryCount() >= MAX_RETRY) {
            if (refundMapper.markFailed(refund.id()) > 0) {
                supportMapper.insertManualReview("REFUND_EXHAUSTED", "REFUND", refund.id(),
                        "환불 재시도 소진: 주문 " + refund.orderId() + " 금액 " + refund.amount());
            }
            return;
        }
        Payment payment = paymentMapper.findById(refund.paymentId());
        PgClient.PgResult result;
        try {
            result = pgClient.cancel(payment.paymentKey(), refund.amount(), refund.reason());
        } catch (Exception e) {
            log.warn("pg cancel failed refundId={}", refund.id(), e);
            scheduleRetry(refund);
            return;
        }
        switch (result.status()) {
            case CANCELED, PARTIAL_CANCELED -> {
                if (refundMapper.markDone(refund.id()) > 0) {
                    paymentMapper.applyCancel(payment.id(), refund.amount());
                    supportMapper.insertHistory(refund.orderId(), payment.id(), "REFUND_DONE",
                            null, null, "SYSTEM", refund.reason() + " " + refund.amount() + "원");
                }
            }
            case FAILED, NOT_FOUND -> {
                // 업무 거절은 재시도하지 않음 (9.3)
                if (refundMapper.markFailed(refund.id()) > 0) {
                    supportMapper.insertManualReview("REFUND_REJECTED", "REFUND", refund.id(),
                            "PG 취소 거절: " + result.raw());
                }
            }
            default -> scheduleRetry(refund); // UNKNOWN → 확인 필요, 재시도
        }
    }

    private void scheduleRetry(RefundRequest refund) {
        Duration delay = BACKOFF[Math.min(refund.retryCount(), BACKOFF.length - 1)];
        refundMapper.markRetryWait(refund.id(), Instant.now().plus(delay));
    }

    /** 재시도 대기 작업 */
    public void retryDue() {
        refundMapper.findRetryDue().forEach(this::attempt);
    }
}
