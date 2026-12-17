package com.reservepay.settlement.dto;

import com.reservepay.settlement.model.Holiday;
import java.time.LocalDate;

public record HolidayResponse(LocalDate date, String name) {

    public static HolidayResponse from(Holiday holiday) {
        return new HolidayResponse(holiday.holidayDate(), holiday.name());
    }
}
