package com.reservepay.redis.service;

import com.reservepay.contracts.RateLimiter;
import io.lettuce.core.ScriptOutputType;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 요청 제한 — 명세 17.3. 서버 여러 대가 함께 센다. Redis를 쓸 수 없는 동안은 서버마다 따로 센다 */
@Component
public class RedisRateLimiter implements RateLimiter {

    private static final String PREFIX = "rate:";

    /** 기간은 첫 요청부터 잰다 */
    private static final String COUNT = """
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
            return n
            """;

    private final RedisConnector redis;
    private final RateLimiter local = new RateLimiter.Local();

    public RedisRateLimiter(RedisConnector redis) {
        this.redis = redis;
    }

    @Override
    public boolean allow(String key, int limit, Duration window) {
        Optional<Long> count = redis.run(c -> c.<Long>eval(COUNT, ScriptOutputType.INTEGER,
                new String[] {PREFIX + key}, Long.toString(window.toMillis())));
        return count.map(n -> n <= limit).orElseGet(() -> local.allow(key, limit, window));
    }
}
