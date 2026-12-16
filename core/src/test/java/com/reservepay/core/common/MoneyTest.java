package com.reservepay.core.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void 수수료는_3퍼센트_원_미만_절사() {
        assertEquals(1_200, Money.rate(40_000, 300));
        assertEquals(0, Money.rate(33, 300));      // 0.99원 → 0원
        assertEquals(29, Money.rate(999, 300));    // 29.97원 → 29원
    }
}
