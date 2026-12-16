package com.reservepay.contracts.event;

import java.util.List;

/** 데모 회원이 만들어짐. 각 플러그인이 자기 데모 데이터를 이어서 만든다 */
public record DemoMembersCreated(Long customerId, List<Long> ownerIds) {}
