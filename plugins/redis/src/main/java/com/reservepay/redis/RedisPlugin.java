package com.reservepay.redis;

import com.reservepay.core.plugin.Plugin;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.ComponentScan;

/**
 * Redis: 좌석 선점 카운터, 조회 캐시, 요청 제한 — 명세 7, 8, 17.3.
 * REDIS_URL이 있을 때만 켜진다. 없거나 Redis가 멈추면 DB만으로 동작한다
 */
@AutoConfiguration
@ComponentScan
@ConditionalOnExpression("!'${REDIS_URL:}'.isEmpty()")
public class RedisPlugin implements Plugin {

    @Override
    public String id() {
        return "redis";
    }

    @Override
    public int order() {
        return 5;
    }
}
