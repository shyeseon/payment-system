package com.reservepay.settlement.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BusinessDaysTest {

    private static final Set<LocalDate> NONE = Set.of();

    @Test
    void 영업일_계산은_주말을_건너뛴다() {
        // 2026-12-17(목) + 2영업일 = 12-21(월)
        assertEquals(LocalDate.of(2026, 12, 21), BusinessDays.add(LocalDate.of(2026, 12, 17), 2, NONE));
        // 금요일 + 2영업일 = 화요일
        assertEquals(LocalDate.of(2026, 12, 22), BusinessDays.add(LocalDate.of(2026, 12, 18), 2, NONE));
        // 수요일 + 2영업일 = 금요일
        assertEquals(LocalDate.of(2026, 12, 18), BusinessDays.add(LocalDate.of(2026, 12, 16), 2, NONE));
    }

    @Test
    void 공휴일과_대체공휴일도_건너뛴다() {
        Set<LocalDate> holidays = Set.of(LocalDate.of(2027, 2, 6), LocalDate.of(2027, 2, 7),
                LocalDate.of(2027, 2, 8), LocalDate.of(2027, 2, 9));
        // 2027-02-04(목) + 2영업일: 5일(금), 설 연휴(토~화)를 지나 10일(수)
        assertEquals(LocalDate.of(2027, 2, 10), BusinessDays.add(LocalDate.of(2027, 2, 4), 2, holidays));
        assertFalse(BusinessDays.isBusinessDay(LocalDate.of(2027, 2, 9), holidays));
    }
}
