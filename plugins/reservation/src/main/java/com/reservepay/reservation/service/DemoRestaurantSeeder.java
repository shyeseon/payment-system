package com.reservepay.reservation.service;

import com.reservepay.core.common.Kst;
import com.reservepay.contracts.event.DemoMembersCreated;
import com.reservepay.reservation.mapper.RestaurantMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** 데모 식당 두 곳과 7일치 좌석 */
@Component
public class DemoRestaurantSeeder {

    private final RestaurantMapper restaurantMapper;

    public DemoRestaurantSeeder(RestaurantMapper restaurantMapper) {
        this.restaurantMapper = restaurantMapper;
    }

    @EventListener
    public void seed(DemoMembersCreated event) {
        Long r1 = restaurantMapper.insert(event.ownerIds().get(0), "스시 오마카세 하나");
        restaurantMapper.insertPolicy(r1, 20_000, true);   // 1인당 예약금 2만원
        Long r2 = restaurantMapper.insert(event.ownerIds().get(1), "동네 파스타");
        restaurantMapper.insertPolicy(r2, 0, true);        // 예약금 없는 식당 (4.6)

        // 오늘부터 7일간 18:00 / 20:00 슬롯, 좌석 20
        LocalDate today = Kst.today();
        for (int d = 0; d < 7; d++) {
            for (LocalTime t : new LocalTime[]{LocalTime.of(18, 0), LocalTime.of(20, 0)}) {
                Instant slotAt = today.plusDays(d).atTime(t).atZone(Kst.ZONE).toInstant();
                restaurantMapper.insertSlot(r1, slotAt, 20);
                restaurantMapper.insertSlot(r2, slotAt, 20);
            }
        }
    }
}
