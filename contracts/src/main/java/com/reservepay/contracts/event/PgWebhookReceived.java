package com.reservepay.contracts.event;

/** 서명 검증을 마친 PG 웹훅. paymentKey는 우리 결제 ID이고 알 수 없으면 null */
public record PgWebhookReceived(String messageId, String paymentKey, String eventType, String body) {}
