package com.reservepay.websecurity.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 웹 보안 플러그인만 쓰는 오류 코드 */
public final class WebSecurityErrors {

    public static final ErrorCode SEC_4001 = new ErrorCode("SEC-4001", 403, "요청을 확인할 수 없습니다.",
            "화면을 새로 고친 뒤 다시 시도해 주세요.", Retry.NO);

    private WebSecurityErrors() {}
}
