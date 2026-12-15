package com.reservepay.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class KstTest {

    @Test
    void 영업일_계산은_주말을_건너뛴다() {
        // 2026-12-17(목) + 2영업일 = 12-21(월)
        assertEquals(LocalDate.of(2026, 12, 21), Kst.addBusinessDays(LocalDate.of(2026, 12, 17), 2));
        // 금요일 + 2영업일 = 화요일
        assertEquals(LocalDate.of(2026, 12, 22), Kst.addBusinessDays(LocalDate.of(2026, 12, 18), 2));
        // 수요일 + 2영업일 = 금요일
        assertEquals(LocalDate.of(2026, 12, 18), Kst.addBusinessDays(LocalDate.of(2026, 12, 16), 2));
    }
}
