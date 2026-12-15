package com.reservepay.payment;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.List;

/** 웹훅은 저장만 동기, 처리는 비동기 — 설계서 6.8, 11.1 */
@Service
public class WebhookService {

    @Mapper
    public interface PaymentEventMapper {
        @Select("""
                INSERT INTO payment_event(webhook_message_id, payment_key, event_type, body)
                VALUES (#{messageId}, #{paymentKey}, #{eventType}, #{body}::jsonb) RETURNING id
                """)
        Long insert(@Param("messageId") String messageId, @Param("paymentKey") String paymentKey,
                    @Param("eventType") String eventType, @Param("body") String body);

        record PendingEvent(Long id, String paymentKey, String eventType) {}

        @Select("SELECT id, payment_key, event_type FROM payment_event WHERE processed = false ORDER BY received_at LIMIT 50")
        List<PendingEvent> findUnprocessed();

        @Update("UPDATE payment_event SET processed = true WHERE id = #{id}")
        int markProcessed(Long id);
    }

    private final PaymentEventMapper eventMapper;

    public WebhookService(PaymentEventMapper eventMapper) {
        this.eventMapper = eventMapper;
    }

    /** 웹훅 메시지 ID 유니크로 한 번만 저장 — 설계서 6.7. 중복은 조용히 무시 */
    public void store(String messageId, String paymentKey, String eventType, String body) {
        try {
            eventMapper.insert(messageId, paymentKey, eventType, body);
        } catch (DuplicateKeyException ignored) {
            // 재전송된 웹훅
        }
    }
}
