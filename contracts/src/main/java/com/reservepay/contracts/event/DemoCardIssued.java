package com.reservepay.contracts.event;

/** 가짜 PG가 데모 카드를 발급함 */
public record DemoCardIssued(Long memberId, String pgChannel, String billingKey, String cardLabel) {}
