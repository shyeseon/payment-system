package com.reservepay.operation.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.operation.mapper.OperationMapper;
import com.reservepay.operation.model.ManualReview;
import java.util.List;
import org.springframework.stereotype.Service;

/** 거래 이력, 감사, 수동 확인 큐 */
@Service
public class OperationService implements OperationLog {

    private final OperationMapper operationMapper;

    public OperationService(OperationMapper operationMapper) {
        this.operationMapper = operationMapper;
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

    public List<ManualReview> reviews(String status) {
        return operationMapper.findManualReviews(status);
    }

    public void resolveReview(Long id, String note, Long adminId) {
        if (operationMapper.resolveManualReview(id, note, adminId) == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        audit(adminId, "MANUAL_REVIEW_RESOLVE", "MANUAL_REVIEW", id.toString(), note);
    }
}
