package com.reservepay.settlement.service;

import java.time.DayOfWeek;
import java.time.LocalDate;

final class BusinessDays {

    private BusinessDays() {}

    /** 영업일 더하기. shortcut: 주말만 제외하고 공휴일은 반영하지 않음, 공휴일 정산이 필요해지면 휴일 테이블 추가 */
    static LocalDate add(LocalDate from, int days) {
        LocalDate d = from;
        int added = 0;
        while (added < days) {
            d = d.plusDays(1);
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                added++;
            }
        }
        return d;
    }
}
