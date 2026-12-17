package com.reservepay.reservation.mapper;

import com.reservepay.reservation.model.Restaurant;
import com.reservepay.reservation.model.RestaurantPolicy;
import com.reservepay.reservation.model.SeatSlot;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface RestaurantMapper {

    List<Restaurant> findAll();

    Restaurant findById(Long id);

    Restaurant findByOwner(Long ownerMemberId);

    int rename(@Param("id") Long id, @Param("name") String name);

    Long insert(@Param("ownerMemberId") Long ownerMemberId, @Param("name") String name);

    // ---- policy: 최신 행이 현재 정책 (6.4) ----

    RestaurantPolicy findCurrentPolicy(Long restaurantId);

    Long insertPolicy(@Param("restaurantId") Long restaurantId, @Param("depositPerPerson") int depositPerPerson,
                      @Param("autoPayEnabled") boolean autoPayEnabled);

    // ---- seat_slot ----

    List<SeatSlot> findSlots(@Param("restaurantId") Long restaurantId, @Param("from") Instant from, @Param("to") Instant to);

    SeatSlot findSlotById(Long id);

    Long insertSlot(@Param("restaurantId") Long restaurantId, @Param("slotAt") Instant slotAt, @Param("totalSeats") int totalSeats);

    /** 이미 있는 시간대는 건너뛰고 새로 만든 수를 돌려준다 */
    int insertSlots(@Param("restaurantId") Long restaurantId, @Param("slotAts") List<Instant> slotAts,
                    @Param("totalSeats") int totalSeats);

    /** 내 식당의 시간대만, 예약된 좌석 수 이상으로만 바꾼다 */
    int updateTotalSeats(@Param("slotId") Long slotId, @Param("restaurantId") Long restaurantId,
                         @Param("totalSeats") int totalSeats);

    /** 좌석 선점: 조건부 UPDATE — 명세 7장 1단계. 0이면 초과 예약 */
    int holdSeats(@Param("slotId") Long slotId, @Param("count") int count);

    /** 좌석 반환 */
    int releaseSeats(@Param("slotId") Long slotId, @Param("count") int count);
}
