package com.reservepay.contracts;

import com.reservepay.contracts.Reservations.OrderInfo;

/** 정산 플러그인이 제공. 식당에 지급할 금액의 기록. 플러그인이 없으면 {@link #NONE} */
public interface SettlementLedger {

    String NOSHOW_PENALTY = "NOSHOW_PENALTY";
    String LATE_CANCEL_PENALTY = "LATE_CANCEL_PENALTY";

    void addPenalty(OrderInfo order, Long paymentId, String entryType, long gross);

    /** 자동결제 식사비. paymentId는 전액 포인트 결제면 null */
    void addMeal(OrderInfo order, Long paymentId, long gross);

    /** 지급 전인 식사비 기록을 지운다. 이미 지급·보류돼 지우지 못하면 false */
    boolean cancelMeal(Long orderId);

    /** 노쇼 확정을 되돌릴 때 지급 전인 노쇼 위약금만 지운다. 이미 지급·보류돼 지우지 못하면 false */
    boolean cancelNoShowPenalty(Long orderId);

    SettlementLedger NONE = new SettlementLedger() {
        @Override
        public void addPenalty(OrderInfo order, Long paymentId, String entryType, long gross) {}

        @Override
        public void addMeal(OrderInfo order, Long paymentId, long gross) {}

        @Override
        public boolean cancelMeal(Long orderId) {
            return true;
        }

        @Override
        public boolean cancelNoShowPenalty(Long orderId) {
            return true;
        }
    };
}
