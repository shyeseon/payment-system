package com.reservepay.contracts;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 요청 제한 — 명세 17.3. Redis 플러그인이 제공하면 서버 여러 대가 함께 세고,
 * 없거나 장애면 {@link Local}로 서버마다 따로 센다
 */
public interface RateLimiter {

    /** 이번 요청을 포함해 기간 안의 횟수가 limit 이하면 true */
    boolean allow(String key, int limit, Duration window);

    /** 서버 메모리에서 세는 구현. 기간은 처음 요청한 때부터 잰다 */
    final class Local implements RateLimiter {

        private static final int CLEANUP_SIZE = 10_000;

        private final ConcurrentHashMap<String, long[]> counters = new ConcurrentHashMap<>(); // {기간이 끝나는 시각, 횟수}

        @Override
        public boolean allow(String key, int limit, Duration window) {
            long now = System.currentTimeMillis();
            if (counters.size() > CLEANUP_SIZE) {
                counters.values().removeIf(c -> c[0] <= now);
            }
            long[] counter = counters.compute(key, (k, c) -> c == null || c[0] <= now
                    ? new long[] {now + window.toMillis(), 1} : new long[] {c[0], c[1] + 1});
            return counter[1] <= limit;
        }
    }
}
