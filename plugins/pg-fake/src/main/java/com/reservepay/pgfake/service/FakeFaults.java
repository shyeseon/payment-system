package com.reservepay.pgfake.service;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** 채널별 장애 주입 상태. 켜진 채널은 호출하면 예외가 나서 응답을 못 받은 것처럼 보인다 */
@Component
@ConditionalOnExpression("'${reservepay.pg.channels}'.contains('FAKE_')")
public class FakeFaults {

    private final Set<String> broken = ConcurrentHashMap.newKeySet();

    public void set(String channel, boolean on) {
        if (on) {
            broken.add(channel);
        } else {
            broken.remove(channel);
        }
    }

    void check(String channel) {
        if (broken.contains(channel)) {
            throw new IllegalStateException("fault injected: " + channel);
        }
    }
}
