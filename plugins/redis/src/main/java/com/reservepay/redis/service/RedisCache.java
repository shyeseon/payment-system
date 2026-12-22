package com.reservepay.redis.service;

import com.reservepay.contracts.Cache;
import io.lettuce.core.SetArgs;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 조회 캐시 — 명세 8장. Redis를 쓸 수 없으면 없는 것으로 답해 DB에서 읽게 한다 */
@Component
public class RedisCache implements Cache {

    private static final String PREFIX = "cache:";
    private static final String MISS = "";

    private final RedisConnector redis;

    public RedisCache(RedisConnector redis) {
        this.redis = redis;
    }

    @Override
    public Optional<String> get(String key) {
        return redis.run(c -> {
            String value = c.get(PREFIX + key);
            return value == null ? MISS : value;
        }).filter(value -> !value.isEmpty());
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        redis.run(c -> c.set(PREFIX + key, value, SetArgs.Builder.px(ttl.toMillis())));
    }

    @Override
    public void evict(String key) {
        redis.run(c -> c.del(PREFIX + key));
    }
}
