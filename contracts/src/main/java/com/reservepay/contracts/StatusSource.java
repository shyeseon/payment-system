package com.reservepay.contracts;

import java.util.List;

/** 플러그인이 자기 상태를 알린다. 운영 플러그인이 모아 기능 상태 API, 지표, 경보에 쓴다 — 명세 9.6, 15 */
public interface StatusSource {

    /** 화면이 기능을 줄이거나 끌 때 보는 상태 */
    default List<Feature> features() {
        return List.of();
    }

    default List<Metric> metrics() {
        return List.of();
    }

    enum Level { NORMAL, DEGRADED, DOWN }

    /** message: 사용자에게 보여 줄 안내. 정상이면 null */
    record Feature(String name, Level level, String message) {
        public static Feature normal(String name) {
            return new Feature(name, Level.NORMAL, null);
        }
    }

    /** alertAt: 값이 이 이상이면 경보. 경보를 내지 않는 지표는 null */
    record Metric(String name, long value, Long alertAt, String description) {}
}
