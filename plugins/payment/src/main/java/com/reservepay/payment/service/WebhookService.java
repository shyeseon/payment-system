package com.reservepay.payment.service;

import com.reservepay.contracts.event.PgWebhookReceived;
import com.reservepay.payment.mapper.PaymentEventMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** PG 플러그인이 검증한 웹훅을 저장만 동기로 하고, 처리는 비동기로 한다 — 명세 6.8, 11.1 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);

    private final PaymentEventMapper eventMapper;
    private final PaymentService paymentService;

    public WebhookService(PaymentEventMapper eventMapper, PaymentService paymentService) {
        this.eventMapper = eventMapper;
        this.paymentService = paymentService;
    }

    /** 웹훅 메시지 ID 유니크로 한 번만 저장 — 명세 6.7. 중복은 조용히 무시 */
    @EventListener
    public void store(PgWebhookReceived event) {
        try {
            eventMapper.insert(event.messageId(), event.paymentKey(), event.eventType(), event.body());
        } catch (DuplicateKeyException ignored) {
            // 재전송된 웹훅
        }
    }

    @Scheduled(fixedDelay = 10_000)
    public void processStored() {
        eventMapper.findUnprocessed().forEach(event -> {
            try {
                paymentService.handleEvent(event.paymentKey());
            } catch (Exception e) {
                log.error("webhook event failed id={}", event.id(), e);
            } finally {
                eventMapper.markProcessed(event.id());
            }
        });
    }
}
