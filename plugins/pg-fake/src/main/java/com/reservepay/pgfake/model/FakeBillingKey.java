package com.reservepay.pgfake.model;

public record FakeBillingKey(Long id, String billingKey, String cardLabel, Boolean alwaysDecline, String status) {}
