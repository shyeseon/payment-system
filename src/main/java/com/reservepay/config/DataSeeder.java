package com.reservepay.config;

import com.reservepay.member.MemberMapper;
import com.reservepay.restaurant.RestaurantMapper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 데모 데이터. 계정 비밀번호는 모두 password123! */
@Configuration
@ConditionalOnProperty(name = "reservepay.seed", havingValue = "true")
public class DataSeeder {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    @Bean
    CommandLineRunner seed(MemberMapper memberMapper, RestaurantMapper restaurantMapper, PasswordEncoder encoder) {
        return args -> {
            if (memberMapper.count() > 0) {
                return;
            }
            String hash = encoder.encode("password123!");
            memberMapper.insert("admin@demo.io", hash, "운영자", "ADMIN");
            Long customer = memberMapper.insert("customer@demo.io", hash, "김손님", "CUSTOMER");
            Long owner1 = memberMapper.insert("owner1@demo.io", hash, "박사장", "OWNER");
            Long owner2 = memberMapper.insert("owner2@demo.io", hash, "이사장", "OWNER");

            Long r1 = restaurantMapper.insert(owner1, "스시 오마카세 하나");
            restaurantMapper.insertPolicy(r1, 20_000);   // 1인당 예약금 2만원
            Long r2 = restaurantMapper.insert(owner2, "동네 파스타");
            restaurantMapper.insertPolicy(r2, 0);        // 예약금 없는 식당 (4.6)

            // 오늘부터 7일간 18:00 / 20:00 슬롯, 좌석 20
            LocalDate today = LocalDate.now(KST);
            for (int d = 0; d < 7; d++) {
                for (LocalTime t : new LocalTime[]{LocalTime.of(18, 0), LocalTime.of(20, 0)}) {
                    Instant slotAt = today.plusDays(d).atTime(t).atZone(KST).toInstant();
                    restaurantMapper.insertSlot(r1, slotAt, 20);
                    restaurantMapper.insertSlot(r2, slotAt, 20);
                }
            }
            log.info("demo data seeded: admin@demo.io / customer@demo.io / owner1@demo.io / owner2@demo.io (pw: password123!), customerId={}", customer);
        };
    }
}
