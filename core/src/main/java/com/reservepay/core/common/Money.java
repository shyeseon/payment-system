package com.reservepay.core.common;

public final class Money {

    private Money() {}

    /** 비율 계산. 10,000분의 1 단위, 원 미만 절사 — 명세 16.2 #3 */
    public static long rate(long amount, int bps) {
        return amount * bps / 10_000;
    }
}
