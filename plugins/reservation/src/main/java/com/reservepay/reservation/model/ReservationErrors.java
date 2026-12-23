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

    public static final ErrorCode RSV_2008 = new ErrorCode("RSV-2008", 409, "이미 등록한 식당이 있습니다.",
            "계정 하나에 식당 하나만 등록할 수 있습니다.", Retry.NO);
    public static final ErrorCode RSV_2009 = new ErrorCode("RSV-2009", 409, "이미 예약된 좌석보다 적게 줄일 수 없습니다.",
            "예약된 좌석 수를 확인해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2010 = new ErrorCode("RSV-2010", 409, "이 식당은 자동결제를 사용하지 않습니다.",
            "자동결제 없이 예약해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2012 = new ErrorCode("RSV-2012", 409, "같은 날 이 식당에 이미 예약이 있습니다.",
            "기존 예약을 확인하거나 취소한 뒤 다시 예약해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2013 = new ErrorCode("RSV-2013", 409, "결제를 확인하는 중이라 지금은 취소할 수 없습니다.",
            "결제 결과가 나온 뒤 다시 시도해 주세요.", Retry.YES);
    public static final ErrorCode RSV_2011 = new ErrorCode("RSV-2011", 429, "예약 요청이 너무 많습니다.",
            "잠시 후 다시 시도해 주세요.", Retry.YES);

    private ReservationErrors() {}
}
