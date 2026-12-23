package com.reservepay.reservation.mapper;

import com.reservepay.reservation.model.Order;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface OrderMapper {

    Long insert(@Param("memberId") Long memberId, @Param("restaurantId") Long restaurantId,
                @Param("seatSlotId") Long seatSlotId, @Param("slotAt") Instant slotAt,
                @Param("headcount") int headcount, @Param("depositAmount") long depositAmount,
                @Param("feeRateBps") int feeRateBps, @Param("refundRule") String refundRule,
                @Param("status") String status, @Param("idempotencyKey") String idempotencyKey,
                @Param("holdExpiresAt") Instant holdExpiresAt, @Param("autoPay") boolean autoPay);

    Order findById(Long id);

    Order findByIdempotencyKey(@Param("memberId") Long memberId, @Param("key") String key);

    List<Order> findByMember(Long memberId);

    List<Order> findByRestaurantBetween(@Param("restaurantId") Long restaurantId,
                                        @Param("from") Instant from, @Param("to") Instant to);

    /** 상태 전이: 정의된 이동만 허용, 조건부 UPDATE — 명세 6.5, 6.7 */
    int transition(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    int confirmVisitOrNoShow(@Param("id") Long id, @Param("to") String to, @Param("confirmedBy") String confirmedBy);

    /** 예약금 없는 예약의 동시 보유 제한 — 명세 4.6 */
    int countActiveNoDeposit(Long memberId);

    /** 트랜잭션이 끝날 때까지 같은 회원의 같은 식당 예약 요청을 기다리게 한다 */
    String lockMemberRestaurant(@Param("memberId") Long memberId, @Param("restaurantId") Long restaurantId);

    /** 같은 식당, 같은 날(한국 시간)에 살아 있는 예약 수. 취소·만료·결제 실패·방문·노쇼로 끝난 예약은 세지 않는다 */
    int countActiveSameDay(@Param("memberId") Long memberId, @Param("restaurantId") Long restaurantId,
                           @Param("slotAt") Instant slotAt);

    List<Order> findExpiredHolds();

    /** 예약일이 지난 확정 건 → 확정 대기 (4.3) */
    int sweepToAwaitingConfirm();

    /** 기한(3일)이 지난 확정 대기 건 (4.3) */
    List<Order> findAwaitingOverdue(Instant before);
}
