package com.reservepay.member.service;

import com.reservepay.contracts.event.DemoMembersCreated;
import com.reservepay.member.mapper.MemberMapper;
import com.reservepay.member.mapper.PayAuthMapper;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** 데모 회원. 계정 비밀번호는 모두 password123! 다른 플러그인은 이벤트를 받아 자기 데모 데이터를 만든다 */
@Component
@ConditionalOnProperty(name = "reservepay.seed", havingValue = "true")
public class DemoMemberSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoMemberSeeder.class);

    private final MemberMapper memberMapper;
    private final PayAuthMapper payAuthMapper;
    private final PasswordEncoder encoder;
    private final ApplicationEventPublisher events;

    public DemoMemberSeeder(MemberMapper memberMapper, PayAuthMapper payAuthMapper, PasswordEncoder encoder,
                            ApplicationEventPublisher events) {
        this.memberMapper = memberMapper;
        this.payAuthMapper = payAuthMapper;
        this.encoder = encoder;
        this.events = events;
    }

    @Override
    public void run(String... args) {
        if (memberMapper.count() > 0) {
            return;
        }
        String hash = encoder.encode("password123!");
        memberMapper.insert("admin@demo.io", hash, "운영자", "ADMIN");
        Long customer = memberMapper.insert("customer@demo.io", hash, "김손님", "CUSTOMER");
        Long owner1 = memberMapper.insert("owner1@demo.io", hash, "박사장", "OWNER");
        Long owner2 = memberMapper.insert("owner2@demo.io", hash, "이사장", "OWNER");
        payAuthMapper.upsertPassword(customer, encoder.encode("123456"));
        events.publishEvent(new DemoMembersCreated(customer, List.of(owner1, owner2)));
        log.info("demo data seeded: admin@demo.io / customer@demo.io / owner1@demo.io / owner2@demo.io "
                + "(pw: password123!), 결제 비밀번호 123456, customerId={}", customer);
    }
}
