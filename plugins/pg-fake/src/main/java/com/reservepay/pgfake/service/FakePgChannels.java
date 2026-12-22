package com.reservepay.pgfake.service;

import com.reservepay.pgfake.mapper.FakePgMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 가짜 PG 채널. 채널 목록에 이름이 있을 때만 켜진다.
 * 두 개를 함께 켜면 주 채널에 장애를 넣고 보조 채널로 우회하는 것을 볼 수 있다 — 명세 9.4
 */
@Configuration
public class FakePgChannels {

    @Bean
    @ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_A')")
    public FakePgClient fakePgA(FakePgMapper mapper, ApplicationEventPublisher events, FakeFaults faults) {
        return new FakePgClient("FAKE_A", mapper, events, faults);
    }

    @Bean
    @ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_B')")
    public FakePgClient fakePgB(FakePgMapper mapper, ApplicationEventPublisher events, FakeFaults faults) {
        return new FakePgClient("FAKE_B", mapper, events, faults);
    }
}
