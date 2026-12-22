package com.reservepay.core.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.reservepay.core.common.CircuitBreaker.State;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CircuitBreakerTest {

    private final MutableClock clock = new MutableClock();
    private final List<String> changes = new ArrayList<>();
    private final CircuitBreaker breaker = new CircuitBreaker("PG", 5, Duration.ofSeconds(30), 3, clock,
            (name, from, to) -> changes.add(from + ">" + to));

    @Test
    void 연속_5회_실패하면_막는다() {
        fail(4);
        assertTrue(breaker.tryAcquire());
        breaker.record(true); // 성공하면 다시 0부터 센다
        fail(4);
        assertEquals(State.CLOSED, breaker.state());
        fail(1);
        assertEquals(State.OPEN, breaker.state());
        assertFalse(breaker.tryAcquire());
    }

    @Test
    void 삼십초_뒤_시험_호출은_3건만_통과한다() {
        fail(5);
        clock.plusSeconds(29);
        assertFalse(breaker.allows());
        clock.plusSeconds(1);
        assertTrue(breaker.allows());
        assertTrue(breaker.tryAcquire());
        assertTrue(breaker.tryAcquire());
        assertTrue(breaker.tryAcquire());
        assertFalse(breaker.tryAcquire());
        assertEquals(State.HALF_OPEN, breaker.state());
    }

    @Test
    void 시험_호출_3건이_모두_성공하면_다시_연다() {
        fail(5);
        clock.plusSeconds(30);
        for (int i = 0; i < 3; i++) {
            assertTrue(breaker.tryAcquire());
            breaker.record(true);
        }
        assertEquals(State.CLOSED, breaker.state());
        assertTrue(breaker.tryAcquire());
        assertEquals(List.of("CLOSED>OPEN", "OPEN>HALF_OPEN", "HALF_OPEN>CLOSED"), changes);
    }

    @Test
    void 시험_호출이_하나라도_실패하면_다시_30초_막는다() {
        fail(5);
        clock.plusSeconds(30);
        assertTrue(breaker.tryAcquire());
        breaker.record(true);
        assertTrue(breaker.tryAcquire());
        breaker.record(false);
        assertEquals(State.OPEN, breaker.state());
        clock.plusSeconds(29);
        assertFalse(breaker.tryAcquire());
        clock.plusSeconds(1);
        assertTrue(breaker.tryAcquire());
    }

    @Test
    void 막힌_동안_도착한_늦은_결과는_세지_않는다() {
        fail(5);
        breaker.record(true);
        assertEquals(State.OPEN, breaker.state());
    }

    @Test
    void 시험_호출의_결과가_오지_않으면_30초_뒤_다시_시험한다() {
        fail(5);
        clock.plusSeconds(30);
        for (int i = 0; i < 3; i++) {
            assertTrue(breaker.tryAcquire());
        }
        assertFalse(breaker.tryAcquire());
        clock.plusSeconds(30);
        assertTrue(breaker.tryAcquire());
    }

    private void fail(int times) {
        for (int i = 0; i < times; i++) {
            breaker.record(false);
        }
    }

    static class MutableClock extends Clock {
        private long millis = 1_000_000;

        void plusSeconds(long seconds) {
            millis += seconds * 1000;
        }

        @Override
        public long millis() {
            return millis;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}
