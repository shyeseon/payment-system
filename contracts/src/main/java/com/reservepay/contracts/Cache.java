package com.reservepay.contracts;

import java.time.Duration;
import java.util.Optional;

/**
 * 조회 캐시 — 명세 8장. Redis 플러그인이 제공하고, 없거나 장애면 {@link #NONE}처럼 동작해 DB에서 읽는다.
 * 돈과 좌석 판정에는 쓰지 않는다. 값을 바꾼 쪽이 DB 커밋 뒤에 지운다
 */
public interface Cache {

    Optional<String> get(String key);

    void put(String key, String value, Duration ttl);

    void evict(String key);

    Cache NONE = new Cache() {
        @Override
        public Optional<String> get(String key) {
            return Optional.empty();
        }

        @Override
        public void put(String key, String value, Duration ttl) {}

        @Override
        public void evict(String key) {}
    };
}
