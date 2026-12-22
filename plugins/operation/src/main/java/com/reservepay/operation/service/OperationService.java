package com.reservepay.operation.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.operation.mapper.OperationMapper;
import com.reservepay.operation.model.Alert;
import com.reservepay.operation.model.ManualReview;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 거래 이력, 감사, 수동 확인 큐, 경보 */
@Service
public class OperationService implements OperationLog {

    private static final Logger log = LoggerFactory.getLogger(OperationService.class);
    private static final int MESSAGE_MAX = 500;

    private final OperationMapper operationMapper;
    private final TransactionTemplate separateTx;

    public OperationService(OperationMapper operationMapper, PlatformTransactionManager transactionManager) {
        this.operationMapper = operationMapper;
        // 경보는 호출한 쪽이 롤백해도 남아야 한다
        this.separateTx = new TransactionTemplate(transactionManager);
        this.separateTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void history(Long orderId, Long paymentId, String event, String fromStatus, String toStatus,
                        String actor, String detail) {
        operationMapper.insertHistory(orderId, paymentId, event, fromStatus, toStatus, actor, detail);
    }

    @Override
    public void audit(Long actorMemberId, String action, String targetType, String targetId, String detail) {
        operationMapper.insertAudit(actorMemberId, action, targetType, targetId, detail);
    }

    @Override
    public void review(String kind, String refType, Long refId, String reason) {
        operationMapper.insertManualReview(kind, refType, refId, reason);
    }

    /** 경보를 남기다 실패해도 부른 쪽의 처리는 이어 간다 */
    @Override
    public void alert(String key, String message) {
        String text = message.length() > MESSAGE_MAX ? message.substring(0, MESSAGE_MAX) : message;
        try {
            Boolean opened = separateTx.execute(tx -> operationMapper.raiseAlert(key, text));
            if (Boolean.TRUE.equals(opened)) {
                log.warn("alert opened key={} message={}", key, text);
            }
        } catch (Exception e) {
            log.warn("alert not saved key={} message={}", key, text, e);
        }
    }

    @Override
    public void resolveAlert(String key) {
        try {
            Integer closed = separateTx.execute(tx -> operationMapper.resolveAlertByKey(key));
            if (closed != null && closed > 0) {
                log.info("alert resolved key={}", key);
            }
        } catch (Exception e) {
            log.warn("alert not resolved key={}", key, e);
        }
    }

    public List<ManualReview> reviews(String status) {
        return operationMapper.findManualReviews(status);
    }

    public void resolveReview(Long id, String note, Long adminId) {
        if (operationMapper.resolveManualReview(id, note, adminId) == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        audit(adminId, "MANUAL_REVIEW_RESOLVE", "MANUAL_REVIEW", id.toString(), note);
    }

    public List<Alert> alerts(String status) {
        return operationMapper.findAlerts(status);
    }

    public void resolveAlert(Long id, String note, Long adminId) {
        if (operationMapper.resolveAlertById(id, adminId) == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        audit(adminId, "ALERT_RESOLVE", "ALERT", id.toString(), note);
    }
}
