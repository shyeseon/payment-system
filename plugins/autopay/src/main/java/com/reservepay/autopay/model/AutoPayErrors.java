package com.reservepay.autopay.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 자동결제 플러그인만 쓰는 오류 코드 */
public final class AutoPayErrors {

    public static final ErrorCode PAY_3008 = new ErrorCode("PAY-3008", 402, "등록된 카드로 결제가 거절되었습니다.",
            "현장 결제를 이용하거나 카드를 변경해 주세요.", Retry.NO);

    private AutoPayErrors() {}
}
