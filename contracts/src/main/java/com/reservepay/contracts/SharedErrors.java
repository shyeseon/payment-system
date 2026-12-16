package com.reservepay.contracts;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 두 개 이상의 플러그인이 함께 쓰는 업무 오류 코드 */
public final class SharedErrors {

    public static final ErrorCode RSV_2002 = new ErrorCode("RSV-2002", 409, "이미 처리된 요청입니다.",
            "기존 결과를 확인해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2004 = new ErrorCode("RSV-2004", 409, "이 상태에서는 처리할 수 없습니다.",
            "현재 예약 상태를 확인해 주세요.", Retry.NO);
    public static final ErrorCode RSV_2006 = new ErrorCode("RSV-2006", 409, "자동결제를 사용하려면 카드 등록과 알림 구독이 필요합니다.",
            "카드를 등록하고 알림을 켠 뒤 다시 시도해 주세요.", Retry.NO);
    public static final ErrorCode PAY_3003 = new ErrorCode("PAY-3003", 202, "결제 결과를 확인하고 있습니다.",
            "다시 결제하지 말고 잠시 기다려 주세요.", Retry.CHECK);
    public static final ErrorCode PAY_3007 = new ErrorCode("PAY-3007", 409, "사용 가능한 포인트가 부족합니다.",
            "포인트 사용 금액을 줄여 주세요.", Retry.NO);
    public static final ErrorCode PAY_3010 = new ErrorCode("PAY-3010", 400, "카드를 등록하지 못했습니다.",
            "카드 정보를 확인하고 다시 등록해 주세요.", Retry.NO);

    private SharedErrors() {}
}
