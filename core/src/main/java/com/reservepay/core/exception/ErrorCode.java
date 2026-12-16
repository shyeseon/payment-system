package com.reservepay.core.exception;

/**
 * 오류 코드: 영역-번호, 분류(재시도 가능/불가/확인 필요) — 명세 14장.
 * 여기에는 업무와 무관한 공통 코드만 둔다. 업무 코드는 플러그인의 *Errors에, 함께 쓰면 contracts의 SharedErrors에 둔다
 */
public record ErrorCode(String code, int httpStatus, String message, String action, Retry retry) {

    public enum Retry { YES, NO, CHECK }

    // 공통
    public static final ErrorCode COM_0001 = new ErrorCode("COM-0001", 400, "요청 값이 올바르지 않습니다.",
            "입력 값을 확인해 주세요.", Retry.NO);
    public static final ErrorCode COM_0002 = new ErrorCode("COM-0002", 401, "로그인이 필요합니다.",
            "로그인 후 다시 시도해 주세요.", Retry.NO);
    public static final ErrorCode COM_0003 = new ErrorCode("COM-0003", 403, "권한이 없습니다.",
            "접근 권한을 확인해 주세요.", Retry.NO);
    public static final ErrorCode COM_0004 = new ErrorCode("COM-0004", 404, "대상을 찾을 수 없습니다.",
            "요청 대상을 확인해 주세요.", Retry.NO);
    public static final ErrorCode COM_0999 = new ErrorCode("COM-0999", 500, "일시적인 오류가 발생했습니다.",
            "잠시 후 다시 시도해 주세요.", Retry.YES);
}
