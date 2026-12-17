package com.reservepay.member.model;

/** 등록용이면 대상과 금액이 없다 */
public record PasskeyChallenge(Long id, String targetType, Long targetId, Long amount) {}
