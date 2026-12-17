package com.reservepay.payment.model;

import com.reservepay.core.exception.ErrorCode;
import com.reservepay.core.exception.ErrorCode.Retry;

/** 결제 플러그인만 쓰는 오류 코드 */
public final class PaymentErrors {

    public static final ErrorCode PAY_3001 = new ErrorCode("PAY-3001", 409, "결제 금액이 주문 금액과 다릅니다.",
            "고객센터에 문의해 주세요.", Retry.CHECK);
    public static final ErrorCode PAY_3002 = new ErrorCode("PAY-3002", 402, "결제가 승인되지 않았습니다.",
            "다른 결제 수단으로 시도해 주세요.", Retry.NO);
    public static final ErrorCode PAY_3004 = new ErrorCode("PAY-3004", 409, "환불 가능 금액을 초과했습니다.",
            "환불 내역을 확인해 주세요.", Retry.NO);
    public static final ErrorCode PAY_3005 = new ErrorCode("PAY-3005", 202, "환불을 접수했습니다. 처리에 시간이 걸릴 수 있습니다.",
            "환불 상태를 확인해 주세요.", Retry.CHECK);
    public static final ErrorCode PAY_3009 = new ErrorCode("PAY-3009", 503, "지금은 결제를 이용할 수 없습니다.",
            "잠시 후 다시 시도해 주세요.", Retry.YES);
    public static final ErrorCode PAY_3011 = new ErrorCode("PAY-3011", 409, "지원하지 않는 결제 수단입니다.",
            "다른 결제 수단을 선택해 주세요.", Retry.NO);
    public static final ErrorCode PAY_2999 = new ErrorCode("PAY-2999", 500, "알 수 없는 결제 오류입니다.",
            "고객센터에 문의해 주세요.", Retry.CHECK);

    private PaymentErrors() {}
}
