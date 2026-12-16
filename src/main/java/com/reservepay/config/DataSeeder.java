package com.reservepay.config;

import com.reservepay.autopay.BillingKeyMapper;
import com.reservepay.fakepg.FakePgClient;
import com.reservepay.fakepg.FakePgMapper;
import com.reservepay.member.MemberMapper;
import com.reservepay.member.PayAuthMapper;
import com.reservepay.push.PushMapper;
import com.reservepay.restaurant.RestaurantMapper;
import org.springframework.security.crypto.encrypt.TextEncryptor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
    CommandLineRunner seed(MemberMapper memberMapper, RestaurantMapper restaurantMapper, PasswordEncoder encoder,
                           PayAuthMapper payAuthMapper, FakePgMapper fakePgMapper,
                           BillingKeyMapper billingKeyMapper, PushMapper pushMapper, TextEncryptor textEncryptor,
                           @Value("${reservepay.pg.channels}") List<String> channels) {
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
            // 2단계 데모: 결제 비밀번호(123456), 등록 카드(빌링키), 푸시 구독
            payAuthMapper.upsertPassword(customer, encoder.encode("123456"));
            if (channels.contains(FakePgClient.CHANNEL)) { // 실제 PG의 카드는 카드 등록창에서만 등록할 수 있다
                String billingKey = "FAKEBKSEED" + customer;
                fakePgMapper.insertBillingKey(billingKey, "데모카드 1234", false);
                billingKeyMapper.insert(customer, FakePgClient.CHANNEL, textEncryptor.encrypt(billingKey), "데모카드 1234");
            }
            pushMapper.upsert(customer, "seed-endpoint-" + customer, "{}");

            log.info("demo data seeded: admin@demo.io / customer@demo.io / owner1@demo.io / owner2@demo.io (pw: password123!), 결제 비밀번호 123456, customerId={}", customer);
        };
    }
}
