package com.reservepay.contracts;

/** 주문 상태. 예약 플러그인이 바꾸고 다른 플러그인은 읽기만 한다 */
public final class OrderStatus {

    public static final String PENDING_PAYMENT = "PENDING_PAYMENT";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String CANCELED = "CANCELED";
    public static final String EXPIRED = "EXPIRED";
    public static final String PAYMENT_FAILED = "PAYMENT_FAILED";
    public static final String AWAITING_CONFIRM = "AWAITING_CONFIRM";
    public static final String VISITED = "VISITED";
    public static final String NO_SHOW = "NO_SHOW";

    private OrderStatus() {}
}
