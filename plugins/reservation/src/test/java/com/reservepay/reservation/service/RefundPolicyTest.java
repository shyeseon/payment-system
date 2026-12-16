package com.reservepay.reservation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class RefundPolicyTest {

    private static final String RULE = RefundPolicy.DEFAULT_RULE_JSON;
    private static final LocalDate SLOT = LocalDate.of(2026, 12, 20);

    @Test
    void 이틀_전까지는_전액_환불() {
        assertEquals(40_000, RefundPolicy.refundAmount(RULE, 40_000, SLOT, SLOT.minusDays(2)));
        assertEquals(40_000, RefundPolicy.refundAmount(RULE, 40_000, SLOT, SLOT.minusDays(10)));
    }

    @Test
    void 하루_전은_절반_환불() {
        assertEquals(20_000, RefundPolicy.refundAmount(RULE, 40_000, SLOT, SLOT.minusDays(1)));
        // 홀수 금액은 원 단위 절사
        assertEquals(10_500, RefundPolicy.refundAmount(RULE, 21_001, SLOT, SLOT.minusDays(1)));
    }

    @Test
    void 당일과_그_이후는_환불_없음() {
        assertEquals(0, RefundPolicy.refundAmount(RULE, 40_000, SLOT, SLOT));
        assertEquals(0, RefundPolicy.refundAmount(RULE, 40_000, SLOT, SLOT.plusDays(1)));
    }
}
