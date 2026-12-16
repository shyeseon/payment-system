package com.reservepay.payment.model;

public record PendingEvent(Long id, String paymentKey, String eventType) {}
