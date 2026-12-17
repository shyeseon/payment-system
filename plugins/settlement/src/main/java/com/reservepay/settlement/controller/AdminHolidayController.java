package com.reservepay.settlement.controller;

import com.reservepay.core.security.AuthFilter;
import com.reservepay.settlement.dto.HolidayRequest;
import com.reservepay.settlement.dto.HolidayResponse;
import com.reservepay.settlement.service.HolidayService;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 운영자: 지급일 계산에 쓰는 공휴일 관리. 바꾸면 아직 지급하지 않은 건의 지급일을 다시 계산한다 */
@RestController
@RequestMapping("/api/v1/admin/holidays")
public class AdminHolidayController {

    private final HolidayService holidayService;

    public AdminHolidayController(HolidayService holidayService) {
        this.holidayService = holidayService;
    }

    @GetMapping
    public List<HolidayResponse> holidays(@RequestParam Year year) {
        return holidayService.find(year.getValue()).stream().map(HolidayResponse::from).toList();
    }

    @PutMapping("/{date}")
    public Map<String, Object> add(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                   @RequestBody @Validated HolidayRequest req, HttpServletRequest request) {
        return Map.of("rescheduled", holidayService.add(date, req.name(), AuthFilter.requireMember(request).id()));
    }

    @DeleteMapping("/{date}")
    public Map<String, Object> remove(@PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                      HttpServletRequest request) {
        return Map.of("rescheduled", holidayService.remove(date, AuthFilter.requireMember(request).id()));
    }
}
