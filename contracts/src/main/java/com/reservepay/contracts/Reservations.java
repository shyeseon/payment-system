package com.reservepay.contracts;

/** 예약 플러그인이 제공. 주문과 식당 조회, 예약금 결제 결과에 따른 주문 상태 변경 */
public interface Reservations {

    /** 없으면 null */
    OrderInfo findOrder(Long orderId);

    /** 없으면 null */
    RestaurantInfo findRestaurant(Long restaurantId);

    /** 사장님 계정의 식당. 없으면 null */
    RestaurantInfo findRestaurantByOwner(Long ownerMemberId);

    /** 결제 대기 → 예약 확정. 호출한 쪽의 트랜잭션에 참여하고, 이미 다른 상태면 false */
    boolean confirmPaid(Long orderId);

    /** 결제 대기 → 결제 실패와 좌석 반환. 호출한 쪽의 트랜잭션에 참여하고, 이미 다른 상태면 false */
    boolean failPayment(Long orderId);

    record RestaurantInfo(Long id, Long ownerMemberId, String name) {}

    record OrderInfo(Long id, Long memberId, Long restaurantId, int feeRateBps, boolean autoPay, String status) {

        public boolean awaitingPayment() {
            return OrderStatus.PENDING_PAYMENT.equals(status);
        }

        public boolean confirmed() {
            return OrderStatus.CONFIRMED.equals(status);
        }

        /** 결제가 승인돼도 쓸 수 없는 주문 */
        public boolean closedWithoutPayment() {
            return OrderStatus.CANCELED.equals(status) || OrderStatus.EXPIRED.equals(status)
                    || OrderStatus.PAYMENT_FAILED.equals(status);
        }

        /** 매장에서 식사비를 청구할 수 있는 주문 */
        public boolean chargeable() {
            return confirmed() || OrderStatus.AWAITING_CONFIRM.equals(status);
        }
    }
}
