package com.reservepay.order;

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

    @Test
    void 수수료는_3퍼센트_원_미만_절사() {
        assertEquals(1_200, RefundPolicy.fee(40_000, 300));
        assertEquals(0, RefundPolicy.fee(33, 300));      // 0.99원 → 0원
        assertEquals(29, RefundPolicy.fee(999, 300));    // 29.97원 → 29원
    }
}
