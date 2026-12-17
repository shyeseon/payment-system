package com.reservepay.settlement.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 정산 플러그인만 쓰는 오류 코드 */
public final class SettlementErrors {

    public static final ErrorCode STL_5001 = new ErrorCode("STL-5001", 409, "정산 처리 중 충돌이 발생했습니다.",
            "잠시 후 다시 시도해 주세요.", Retry.YES);

    public static final ErrorCode STL_5002 = new ErrorCode("STL-5002", 409, "지급이 완료되지 않아 정산서가 없습니다.",
            "지급이 완료된 뒤 다시 확인해 주세요.", Retry.NO);

    private SettlementErrors() {}
}
