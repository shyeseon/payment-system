package com.reservepay.operation.mapper;

import com.reservepay.operation.model.Alert;
import com.reservepay.operation.model.ManualReview;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface OperationMapper {

    void insertHistory(@Param("orderId") Long orderId, @Param("paymentId") Long paymentId,
                       @Param("event") String event, @Param("fromStatus") String fromStatus,
                       @Param("toStatus") String toStatus, @Param("actor") String actor,
                       @Param("detail") String detail);

    void insertAudit(@Param("actorMemberId") Long actorMemberId, @Param("action") String action,
                     @Param("targetType") String targetType, @Param("targetId") String targetId,
                     @Param("detail") String detail);

    void insertManualReview(@Param("kind") String kind, @Param("refType") String refType,
                            @Param("refId") Long refId, @Param("reason") String reason);

    List<ManualReview> findManualReviews(String status);

    int resolveManualReview(@Param("id") Long id, @Param("note") String note, @Param("resolvedBy") Long resolvedBy);

    long countOpenReviews();

    long oldestOpenReviewMinutes();

    // ---- alert ----

    boolean raiseAlert(@Param("key") String key, @Param("message") String message);

    int resolveAlertByKey(String key);

    int resolveAlertById(@Param("id") Long id, @Param("resolvedBy") Long resolvedBy);

    List<Alert> findAlerts(String status);
}
