package com.reservepay.member.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 회원 플러그인만 쓰는 오류 코드 */
public final class MemberErrors {

    public static final ErrorCode MEM_1001 = new ErrorCode("MEM-1001", 409, "이미 가입된 이메일입니다.",
            "다른 이메일을 사용해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1002 = new ErrorCode("MEM-1002", 401, "이메일 또는 비밀번호가 올바르지 않습니다.",
            "다시 입력해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1003 = new ErrorCode("MEM-1003", 401, "결제 비밀번호가 올바르지 않습니다.",
            "다시 입력해 주세요. 5회 실패 시 잠깁니다.", Retry.NO);
    public static final ErrorCode MEM_1004 = new ErrorCode("MEM-1004", 403, "결제 비밀번호가 잠겼습니다.",
            "고객센터(운영자)에 잠금 해제를 요청해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1005 = new ErrorCode("MEM-1005", 409, "결제 비밀번호가 등록되어 있지 않습니다.",
            "결제 비밀번호를 먼저 등록해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1006 = new ErrorCode("MEM-1006", 401, "패스키를 확인하지 못했습니다.",
            "다시 시도하거나 결제 비밀번호를 사용해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1007 = new ErrorCode("MEM-1007", 409, "등록된 패스키가 없습니다.",
            "결제 비밀번호로 인증하거나 패스키를 등록해 주세요.", Retry.NO);
    public static final ErrorCode MEM_1008 = new ErrorCode("MEM-1008", 429, "로그인 시도가 너무 많습니다.",
            "5분 뒤에 다시 시도해 주세요.", Retry.YES);
    public static final ErrorCode PAY_3006 = new ErrorCode("PAY-3006", 401, "결제 인증이 필요하거나 만료되었습니다.",
            "결제 비밀번호나 패스키로 다시 인증해 주세요.", Retry.NO);

    private MemberErrors() {}
}
