package com.reservepay.common;

/**
 * 오류 코드: 영역-번호, 분류(재시도 가능/불가/확인 필요) — 설계서 14장.
 */
public enum ErrorCode {
    // 공통
    COM_0001("COM-0001", 400, "요청 값이 올바르지 않습니다.", "입력 값을 확인해 주세요.", Retry.NO),
    COM_0002("COM-0002", 401, "로그인이 필요합니다.", "로그인 후 다시 시도해 주세요.", Retry.NO),
    COM_0003("COM-0003", 403, "권한이 없습니다.", "접근 권한을 확인해 주세요.", Retry.NO),
    COM_0004("COM-0004", 404, "대상을 찾을 수 없습니다.", "요청 대상을 확인해 주세요.", Retry.NO),
    COM_0999("COM-0999", 500, "일시적인 오류가 발생했습니다.", "잠시 후 다시 시도해 주세요.", Retry.YES),
    // 회원
    MEM_1001("MEM-1001", 409, "이미 가입된 이메일입니다.", "다른 이메일을 사용해 주세요.", Retry.NO),
    MEM_1002("MEM-1002", 401, "이메일 또는 비밀번호가 올바르지 않습니다.", "다시 입력해 주세요.", Retry.NO),
    MEM_1003("MEM-1003", 401, "결제 비밀번호가 올바르지 않습니다.", "다시 입력해 주세요. 5회 실패 시 잠깁니다.", Retry.NO),
    MEM_1004("MEM-1004", 403, "결제 비밀번호가 잠겼습니다.", "고객센터(운영자)에 잠금 해제를 요청해 주세요.", Retry.NO),
    MEM_1005("MEM-1005", 409, "결제 비밀번호가 등록되어 있지 않습니다.", "결제 비밀번호를 먼저 등록해 주세요.", Retry.NO),
    // 예약
    RSV_2001("RSV-2001", 409, "남은 좌석이 없습니다.", "다른 시간대를 선택해 주세요.", Retry.NO),
    RSV_2002("RSV-2002", 409, "이미 처리된 요청입니다.", "기존 결과를 확인해 주세요.", Retry.NO),
    RSV_2003("RSV-2003", 400, "예약할 수 없는 시간대입니다.", "예약 가능 시간을 확인해 주세요.", Retry.NO),
    RSV_2004("RSV-2004", 409, "이 상태에서는 처리할 수 없습니다.", "현재 예약 상태를 확인해 주세요.", Retry.NO),
    RSV_2005("RSV-2005", 409, "예약금 없는 예약은 동시에 3건까지만 가능합니다.", "기존 예약을 정리해 주세요.", Retry.NO),
    RSV_2006("RSV-2006", 409, "자동결제를 사용하려면 카드 등록과 알림 구독이 필요합니다.", "카드를 등록하고 알림을 켠 뒤 다시 시도해 주세요.", Retry.NO),
    // 결제
    PAY_3001("PAY-3001", 409, "결제 금액이 주문 금액과 다릅니다.", "고객센터에 문의해 주세요.", Retry.CHECK),
    PAY_3002("PAY-3002", 402, "결제가 승인되지 않았습니다.", "다른 결제 수단으로 시도해 주세요.", Retry.NO),
    PAY_3003("PAY-3003", 202, "결제 결과를 확인하고 있습니다.", "다시 결제하지 말고 잠시 기다려 주세요.", Retry.CHECK),
    PAY_3004("PAY-3004", 409, "환불 가능 금액을 초과했습니다.", "환불 내역을 확인해 주세요.", Retry.NO),
    PAY_3005("PAY-3005", 202, "환불을 접수했습니다. 처리에 시간이 걸릴 수 있습니다.", "환불 상태를 확인해 주세요.", Retry.CHECK),
    PAY_3006("PAY-3006", 401, "결제 인증이 필요하거나 만료되었습니다.", "결제 비밀번호로 다시 인증해 주세요.", Retry.NO),
    PAY_3007("PAY-3007", 409, "사용 가능한 포인트가 부족합니다.", "포인트 사용 금액을 줄여 주세요.", Retry.NO),
    PAY_3008("PAY-3008", 402, "등록된 카드로 결제가 거절되었습니다.", "현장 결제를 이용하거나 카드를 변경해 주세요.", Retry.NO),
    PAY_2999("PAY-2999", 500, "알 수 없는 결제 오류입니다.", "고객센터에 문의해 주세요.", Retry.CHECK),
    // 정산
    STL_5001("STL-5001", 409, "정산 처리 중 충돌이 발생했습니다.", "잠시 후 다시 시도해 주세요.", Retry.YES);

    public enum Retry { YES, NO, CHECK }

    public final String code;
    public final int httpStatus;
    public final String message;
    public final String action;
    public final Retry retry;

    ErrorCode(String code, int httpStatus, String message, String action, Retry retry) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
        this.action = action;
        this.retry = retry;
    }
}
