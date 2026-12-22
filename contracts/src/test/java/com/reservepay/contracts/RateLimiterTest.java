package com.reservepay.contracts;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private final RateLimiter limiter = new RateLimiter.Local();

    @Test
    void 기간_안에_정한_횟수까지만_허용한다() {
        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.allow("order:1", 10, Duration.ofMinutes(1)));
        }
        assertFalse(limiter.allow("order:1", 10, Duration.ofMinutes(1)));
        assertTrue(limiter.allow("order:2", 10, Duration.ofMinutes(1))); // 다른 회원은 따로 센다
    }

    @Test
    void 기간이_지나면_다시_허용한다() throws InterruptedException {
        assertTrue(limiter.allow("k", 1, Duration.ofMillis(30)));
        assertFalse(limiter.allow("k", 1, Duration.ofMillis(30)));
        Thread.sleep(50);
        assertTrue(limiter.allow("k", 1, Duration.ofMillis(30)));
    }
}
