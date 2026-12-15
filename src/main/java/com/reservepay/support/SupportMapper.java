package com.reservepay.support;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface SupportMapper {

    // ---- 거래 이력 (15장) ----
    @Insert("""
            INSERT INTO transaction_history(order_id, payment_id, event, from_status, to_status, actor, detail)
            VALUES (#{orderId}, #{paymentId}, #{event}, #{fromStatus}, #{toStatus}, #{actor}, #{detail})
            """)
    void insertHistory(@Param("orderId") Long orderId, @Param("paymentId") Long paymentId,
                       @Param("event") String event, @Param("fromStatus") String fromStatus,
                       @Param("toStatus") String toStatus, @Param("actor") String actor,
                       @Param("detail") String detail);

    // ---- 감사 기록 (15장) ----
    @Insert("""
            INSERT INTO audit_log(actor_member_id, action, target_type, target_id, detail)
            VALUES (#{actorMemberId}, #{action}, #{targetType}, #{targetId}, #{detail})
            """)
    void insertAudit(@Param("actorMemberId") Long actorMemberId, @Param("action") String action,
                     @Param("targetType") String targetType, @Param("targetId") String targetId,
                     @Param("detail") String detail);

    // ---- 알림 발송 대기 (3.2, 5.5): 발송은 디스패처가 비동기로 ----
    @Insert("INSERT INTO notification_outbox(member_id, title, body) VALUES (#{memberId}, #{title}, #{body})")
    void insertNotification(@Param("memberId") Long memberId, @Param("title") String title, @Param("body") String body);

    @Insert("INSERT INTO notification_outbox(member_id, title, body, link) VALUES (#{memberId}, #{title}, #{body}, #{link})")
    void insertNotificationWithLink(@Param("memberId") Long memberId, @Param("title") String title,
                                    @Param("body") String body, @Param("link") String link);

    record Notification(Long id, Long memberId, String channel, String title, String body, String status,
                        String link, java.time.Instant createdAt) {}

    @Select("SELECT * FROM notification_outbox WHERE status = 'PENDING' ORDER BY id LIMIT 100")
    List<Notification> findPendingNotifications();

    @Update("UPDATE notification_outbox SET status = 'SENT' WHERE id = #{id} AND status = 'PENDING'")
    int markNotificationSent(Long id);

    // ---- 수동 확인 큐 (9.5) ----
    @Insert("""
            INSERT INTO manual_review_queue(kind, ref_type, ref_id, reason, status)
            VALUES (#{kind}, #{refType}, #{refId}, #{reason}, 'OPEN')
            """)
    void insertManualReview(@Param("kind") String kind, @Param("refType") String refType,
                            @Param("refId") Long refId, @Param("reason") String reason);

    record ManualReview(Long id, String kind, String refType, Long refId, String reason,
                        String status, String actionNote, Long resolvedBy,
                        java.time.Instant createdAt, java.time.Instant resolvedAt) {}

    @Select("SELECT * FROM manual_review_queue WHERE status = #{status} ORDER BY created_at")
    List<ManualReview> findManualReviews(String status);

    @Update("""
            UPDATE manual_review_queue SET status = 'RESOLVED', action_note = #{note}, resolved_by = #{resolvedBy},
                   resolved_at = now()
            WHERE id = #{id} AND status = 'OPEN'
            """)
    int resolveManualReview(@Param("id") Long id, @Param("note") String note, @Param("resolvedBy") Long resolvedBy);
}
