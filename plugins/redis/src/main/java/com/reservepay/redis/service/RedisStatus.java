package com.reservepay.redis.service;

import com.reservepay.contracts.StatusSource;
import java.util.List;
import org.springframework.stereotype.Component;

/** Redis가 멈춰도 기능은 그대로고 느려질 뿐이라 화면에 알릴 기능 상태는 없다. 지표로만 알린다 */
@Component
public class RedisStatus implements StatusSource {

    private final RedisConnector redis;

    public RedisStatus(RedisConnector redis) {
        this.redis = redis;
    }

    @Override
    public List<Metric> metrics() {
        return List.of(new Metric("redis.blocked", redis.available() ? 0 : 1, null, "Redis 차단 여부(1이면 DB로 처리 중)"));
    }
}
