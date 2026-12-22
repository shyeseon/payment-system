package com.reservepay.redis.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.common.CircuitBreaker;
import com.reservepay.core.common.CircuitBreaker.State;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
import io.lettuce.core.KeyScanCursor;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Redis 연결과 서킷 — 명세 9.2, 9.4. 연속 5회 실패하면 30초 동안 Redis를 부르지 않고,
 * 부른 쪽은 빈 값을 받아 DB로 처리한다. 응답 제한은 1초. 0.3초로 두었더니 부하 시험에서 서버가 바쁠 때
 * 멀쩡한 Redis가 시간 초과로 차단됐다. 꺼진 Redis는 기다리지 않고 바로 실패한다
 */
@Component
public class RedisConnector implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(RedisConnector.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    static final String SEAT_PREFIX = "seat:";
    private static final String ALERT_KEY = "redis.circuit";

    private final RedisClient client;
    private final CircuitBreaker breaker;
    private final OperationLog operationLog;
    private volatile StatefulRedisConnection<String, String> connection;

    public RedisConnector(@Value("${REDIS_URL}") String url, OperationLog operationLog) {
        RedisURI uri = RedisURI.create(url);
        uri.setTimeout(TIMEOUT);
        this.client = RedisClient.create(uri);
        this.client.setOptions(ClientOptions.builder()
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS) // 끊긴 동안 쌓아 두지 않고 바로 실패
                .socketOptions(SocketOptions.builder().connectTimeout(TIMEOUT).build())
                .timeoutOptions(TimeoutOptions.enabled(TIMEOUT))
                .build());
        this.operationLog = operationLog;
        this.breaker = new CircuitBreaker("REDIS", 5, Duration.ofSeconds(30), 3, Clock.systemUTC(),
                this::onStateChange);
    }

    /** Redis를 쓸 수 없으면 빈 값. op는 null을 돌려주면 안 된다 */
    public <T> Optional<T> run(Function<RedisCommands<String, String>, T> op) {
        if (!breaker.tryAcquire()) {
            return Optional.empty();
        }
        try {
            T result = op.apply(connect().sync());
            breaker.record(true);
            return Optional.of(result);
        } catch (Exception e) {
            log.warn("redis call failed: {}", e.toString());
            breaker.record(false);
            return Optional.empty();
        }
    }

    public boolean available() {
        return breaker.allows();
    }

    private StatefulRedisConnection<String, String> connect() {
        StatefulRedisConnection<String, String> current = connection;
        if (current != null && current.isOpen()) {
            return current;
        }
        synchronized (this) {
            if (connection == null || !connection.isOpen()) {
                connection = client.connect();
            }
            return connection;
        }
    }

    private void onStateChange(String name, State from, State to) {
        log.warn("redis circuit {} -> {}", from, to);
        if (to == State.OPEN && from == State.CLOSED) {
            operationLog.alert(ALERT_KEY, "Redis 연속 실패. 좌석 선점과 캐시를 DB로 처리하는 중");
        } else if (to == State.CLOSED) {
            // 멈춘 동안 DB에서만 바뀐 좌석이 있다. 카운터를 지워 DB 값으로 다시 채우게 한다 (9.4)
            clearSeatCounters();
            operationLog.resolveAlert(ALERT_KEY);
        }
    }

    private void clearSeatCounters() {
        try {
            RedisCommands<String, String> commands = connect().sync();
            ScanCursor cursor = ScanCursor.INITIAL;
            do {
                KeyScanCursor<String> page = commands.scan(cursor, ScanArgs.Builder.matches(SEAT_PREFIX + "*").limit(500));
                List<String> keys = page.getKeys();
                if (!keys.isEmpty()) {
                    commands.del(keys.toArray(String[]::new));
                }
                cursor = page;
            } while (!cursor.isFinished());
        } catch (Exception e) {
            log.warn("seat counters not cleared after recovery: {}", e.toString());
        }
    }

    @Override
    public void destroy() {
        client.shutdown();
    }
}
