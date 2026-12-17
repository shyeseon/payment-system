package com.reservepay.settlement.mapper;

import com.reservepay.settlement.model.Holiday;
import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface HolidayMapper {

    List<Holiday> findBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

    void upsert(@Param("date") LocalDate date, @Param("name") String name);

    int delete(LocalDate date);

    /** 휴일이 바뀌면 지급일을 다시 계산해야 하는, 아직 지급하지 않은 원장의 정산 기준일 */
    List<LocalDate> findEventDatesAffectedBy(LocalDate date);

    int updateDueDate(@Param("eventDate") LocalDate eventDate, @Param("dueDate") LocalDate dueDate);
}
