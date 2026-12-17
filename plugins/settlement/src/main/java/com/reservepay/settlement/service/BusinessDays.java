package com.reservepay.settlement.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

final class BusinessDays {

    private BusinessDays() {}

    static LocalDate add(LocalDate from, int days, Set<LocalDate> holidays) {
        LocalDate d = from;
        int added = 0;
        while (added < days) {
            d = d.plusDays(1);
            if (isBusinessDay(d, holidays)) {
                added++;
            }
        }
        return d;
    }

    static boolean isBusinessDay(LocalDate date, Set<LocalDate> holidays) {
        return date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY
                && !holidays.contains(date);
    }
}
