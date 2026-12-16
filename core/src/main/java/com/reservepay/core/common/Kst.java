package com.reservepay.core.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** 시각은 UTC 저장, 날짜 계산은 한국 시간 기준 — 명세 10.1 */
public final class Kst {
    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private Kst() {}

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static LocalDate dateOf(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }
}
