package com.reservepay.reservation.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 예약 플러그인만 쓰는 오류 코드 */
public final class ReservationErrors {

    public static final ErrorCode RSV_2001 = new ErrorCode("RSV-2001", 409, "남은 좌석이 없습니다.",
            "다른 시간대를 선택해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2003 = new ErrorCode("RSV-2003", 400, "예약할 수 없는 시간대입니다.",
            "예약 가능 시간을 확인해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2005 = new ErrorCode("RSV-2005", 409, "예약금 없는 예약은 동시에 3건까지만 가능합니다.",
            "기존 예약을 정리해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2007 = new ErrorCode("RSV-2007", 409, "아직 예약 시간 전입니다.",
            "예약 시간이 지난 뒤 다시 시도해 주세요.", Retry.NO);

    private ReservationErrors() {}
}
