package com.reservepay.settlement.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.settlement.mapper.HolidayMapper;
import com.reservepay.settlement.model.Holiday;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공휴일과 영업일 계산 — 명세 16.2 #4.
 * 정해진 공휴일은 파일로 넣어 두고, 임시공휴일처럼 나중에 정해지는 날은 운영자가 등록한다
 */
@Service
public class HolidayService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HolidayService.class);
    private static final String HOLIDAY_FILE = "holiday/kr-holidays.csv";
    static final int PAYOUT_DELAY_BUSINESS_DAYS = 2; // 2영업일 뒤 지급 (16.2 #4)
    private static final int LOOKAHEAD_DAYS = 30;    // 2영업일을 세기에 충분한 기간

    private final HolidayMapper holidayMapper;
    private final OperationLog operationLog;

    public HolidayService(HolidayMapper holidayMapper, OperationLog operationLog) {
        this.holidayMapper = holidayMapper;
        this.operationLog = operationLog;
    }

    /** 공휴일이 하나도 없는 해만 파일에서 채운다. 운영자가 바꾼 해는 건드리지 않는다 */
    @Override
    @Transactional
    public void run(ApplicationArguments args) throws IOException {
        new ClassPathResource(HOLIDAY_FILE).getContentAsString(StandardCharsets.UTF_8).lines()
                .filter(line -> !line.isBlank())
                .map(line -> line.split(",", 2))
                .map(cols -> new Holiday(LocalDate.parse(cols[0].trim()), cols[1].trim()))
                .collect(Collectors.groupingBy(h -> h.holidayDate().getYear()))
                .forEach((year, holidays) -> {
                    if (find(year).isEmpty()) {
                        holidays.forEach(h -> holidayMapper.upsert(h.holidayDate(), h.name()));
                    }
                });
    }

    public List<Holiday> find(int year) {
        return holidayMapper.findBetween(LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
    }

    /** 정산 기준일의 지급 예정일 */
    LocalDate payoutDueDate(LocalDate eventDate) {
        return BusinessDays.add(eventDate, PAYOUT_DELAY_BUSINESS_DAYS, holidaysFrom(eventDate));
    }

    /** 다음 달의 공휴일이 등록돼 있지 않으면 지급일이 틀릴 수 있어 경고한다 */
    boolean isBusinessDay(LocalDate date) {
        int year = date.plusDays(LOOKAHEAD_DAYS).getYear();
        if (find(year).isEmpty()) {
            log.warn("{}년 공휴일이 등록되지 않아 지급일이 틀릴 수 있음", Year.of(year));
        }
        return BusinessDays.isBusinessDay(date, holidaysFrom(date));
    }

    /** 등록하고 지급일이 바뀌는 원장 수를 돌려준다 */
    @Transactional
    public int add(LocalDate date, String name, Long adminId) {
        holidayMapper.upsert(date, name);
        return afterChange("HOLIDAY_ADD", date, name, adminId);
    }

    @Transactional
    public int remove(LocalDate date, Long adminId) {
        if (holidayMapper.delete(date) == 0) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return afterChange("HOLIDAY_REMOVE", date, null, adminId);
    }

    private int afterChange(String action, LocalDate date, String detail, Long adminId) {
        int rescheduled = holidayMapper.findEventDatesAffectedBy(date).stream()
                .mapToInt(eventDate -> holidayMapper.updateDueDate(eventDate, payoutDueDate(eventDate))).sum();
        operationLog.audit(adminId, action, "HOLIDAY", date.toString(), detail);
        return rescheduled;
    }

    private Set<LocalDate> holidaysFrom(LocalDate date) {
        return holidayMapper.findBetween(date, date.plusDays(LOOKAHEAD_DAYS)).stream()
                .map(Holiday::holidayDate).collect(Collectors.toSet());
    }
}
