package com.reservepay.contracts;

import java.util.List;

/** 결제 플러그인이 제공. 예약금 결제의 생성, 만료, 환불 */
public interface Deposits {

    /** 결제 대기 행을 만들고 PG 채널을 고른다. 주문 생성과 같은 트랜잭션에서 부른다 */
    Deposit create(Long orderId, String method, long amount);

    /** 주문의 예약금 결제. 없으면 null */
    Deposit find(Long orderId);

    /** 환불할 수 있는 승인된 예약금 결제. 없으면 null */
    Deposit findApproved(Long orderId);

    /** 좌석 선점 만료나 결제 전 취소에 맞춰 결제를 닫는다. 승인 요청이 시작됐으면 false이고 닫으면 안 된다 */
    boolean expire(Long orderId);

    /** 환불 접수(멱등)와 첫 시도. 환불 상태를 돌려준다. PG를 호출하므로 트랜잭션 밖에서 부른다 */
    String refund(Long orderId, Long paymentId, long amount, String reason, String refundKey);

    /** 주문에 붙은 모든 결제 (예약금과 식사비) */
    List<PaymentView> payments(Long orderId);

    List<RefundView> refunds(Long orderId);

    /** maxInstallmentMonths: 결제창에서 고를 수 있는 최대 할부 개월. 0이면 일시불만 */
    record Deposit(Long paymentId, String paymentKey, String pgChannel, long remainingCancelable,
                   int maxInstallmentMonths) {}

    /** installmentMonths: 고객이 고른 할부 개월. 0은 일시불, 승인 전이면 null */
    record PaymentView(String paymentKey, Long amount, String status, String method, Long remainingCancelable,
                       Integer installmentMonths) {}

    record RefundView(Long amount, String reason, String status) {

        public boolean done() {
            return "DONE".equals(status);
        }
    }
}
