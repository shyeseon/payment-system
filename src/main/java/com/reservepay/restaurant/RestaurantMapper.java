package com.reservepay.restaurant;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RestaurantMapper {

    @Select("SELECT * FROM restaurant ORDER BY id")
    List<Restaurant> findAll();

    @Select("SELECT * FROM restaurant WHERE id = #{id}")
    Restaurant findById(Long id);

    @Select("SELECT * FROM restaurant WHERE owner_member_id = #{ownerMemberId}")
    Restaurant findByOwner(Long ownerMemberId);

    @Select("INSERT INTO restaurant(owner_member_id, name) VALUES (#{ownerMemberId}, #{name}) RETURNING id")
    Long insert(@Param("ownerMemberId") Long ownerMemberId, @Param("name") String name);

    // ---- policy: 최신 행이 현재 정책 (6.4) ----

    @Select("SELECT * FROM restaurant_policy WHERE restaurant_id = #{restaurantId} ORDER BY created_at DESC, id DESC LIMIT 1")
    RestaurantPolicy findCurrentPolicy(Long restaurantId);

    @Select("INSERT INTO restaurant_policy(restaurant_id, deposit_per_person) VALUES (#{restaurantId}, #{depositPerPerson}) RETURNING id")
    Long insertPolicy(@Param("restaurantId") Long restaurantId, @Param("depositPerPerson") int depositPerPerson);

    // ---- seat_slot ----

    @Select("SELECT * FROM seat_slot WHERE restaurant_id = #{restaurantId} AND slot_at >= #{from} AND slot_at < #{to} ORDER BY slot_at")
    List<SeatSlot> findSlots(@Param("restaurantId") Long restaurantId, @Param("from") Instant from, @Param("to") Instant to);

    @Select("SELECT * FROM seat_slot WHERE id = #{id}")
    SeatSlot findSlotById(Long id);

    @Select("INSERT INTO seat_slot(restaurant_id, slot_at, total_seats) VALUES (#{restaurantId}, #{slotAt}, #{totalSeats}) RETURNING id")
    Long insertSlot(@Param("restaurantId") Long restaurantId, @Param("slotAt") Instant slotAt, @Param("totalSeats") int totalSeats);

    /** 좌석 선점: 조건부 UPDATE — 설계서 7장 1단계. 0이면 초과 예약 */
    @Update("""
            UPDATE seat_slot SET reserved_count = reserved_count + #{count}
            WHERE id = #{slotId} AND reserved_count + #{count} <= total_seats
            """)
    int holdSeats(@Param("slotId") Long slotId, @Param("count") int count);

    /** 좌석 반환 */
    @Update("""
            UPDATE seat_slot SET reserved_count = reserved_count - #{count}
            WHERE id = #{slotId} AND reserved_count - #{count} >= 0
            """)
    int releaseSeats(@Param("slotId") Long slotId, @Param("count") int count);
}
