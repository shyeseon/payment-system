package com.reservepay.payment.service;

import com.reservepay.core.exception.ApiException;
import com.reservepay.contracts.pg.PgClient;
import com.reservepay.contracts.pg.PgClient.Capability;
import com.reservepay.payment.model.PaymentErrors;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 라우팅 계층 — 명세 3.3, 6.3, 9.2, 9.4.
 * 새 결제만 우선순위대로 정상 채널을 고른다. 이미 만든 결제의 승인·조회·취소는
 * 결제 행에 기록된 채널로만 보낸다(다른 채널로 우회하면 이중 결제가 될 수 있다).
 */
@Component
public class PgRouter {

    private static final Logger log = LoggerFactory.getLogger(PgRouter.class);
    private static final int FAILURE_THRESHOLD = 5;                       // 연속 5회 실패 시 차단 (9.2)
    private static final Duration OPEN_DURATION = Duration.ofSeconds(30); // 30초 뒤 다시 시도 (9.2)

    private final Map<String, PgClient> clients = new HashMap<>();
    private final Map<String, Health> health = new HashMap<>();
    private final List<String> priority;
    private final Clock clock;

    @Autowired
    public PgRouter(List<PgClient> clients, @Value("${reservepay.pg.channels}") List<String> priority) {
        this(clients, priority, Clock.systemUTC());
    }

    PgRouter(List<PgClient> clients, List<String> priority, Clock clock) {
        this.priority = priority.stream().map(String::trim).toList();
        this.clock = clock;
        clients.forEach(c -> {
            this.clients.put(c.channel(), c);
            this.health.put(c.channel(), new Health());
        });
        if (this.priority.isEmpty() || !this.clients.keySet().containsAll(this.priority)) {
            throw new IllegalStateException("reservepay.pg.channels=" + priority
                    + " 중 구현체가 없는 채널이 있음. 사용 가능: " + this.clients.keySet());
        }
    }

    /** 새 결제·카드 등록에 쓸 채널. 필요한 기능을 지원하는 채널이 아예 없는 것과 잠시 막힌 것을 구분해 알린다 */
    public PgClient forNewPayment(Set<Capability> required) {
        if (priority.stream().noneMatch(c -> clients.get(c).capabilities().containsAll(required))) {
            throw new ApiException(PaymentErrors.PAY_3011);
        }
        return findAvailable(required).orElseThrow(() -> new ApiException(PaymentErrors.PAY_3009));
    }

    /** 우선순위 순으로, 필요한 기능을 모두 지원하고 차단되지 않은 첫 채널 — 명세 6.3 */
    public Optional<PgClient> findAvailable(Set<Capability> required) {
        return priority.stream().filter(c -> !health.get(c).isOpen()).map(clients::get)
                .filter(c -> c.capabilities().containsAll(required)).findFirst();
    }

    /** 결제 행에 기록된 채널의 구현체 */
    public PgClient get(String channel) {
        PgClient client = clients.get(channel);
        if (client == null) {
            throw new IllegalStateException("등록되지 않은 PG 채널: " + channel);
        }
        return client;
    }

    public Collection<PgClient> all() {
        return clients.values();
    }

    /** 채널 호출. 예외는 UNKNOWN(확인 중)으로 정규화하고 채널 상태를 집계한다. 업무 거절은 장애로 세지 않는다 (9.3) */
    public PgClient.PgResult call(String channel, Function<PgClient, PgClient.PgResult> request) {
        PgClient.PgResult result;
        try {
            result = request.apply(get(channel));
        } catch (Exception e) {
            log.warn("pg call failed channel={}", channel, e);
            result = PgClient.PgResult.unknown(e.getClass().getSimpleName());
        }
        Health h = health.get(channel);
        if (h != null) {
            h.record(channel, result.status() != PgClient.PgStatus.UNKNOWN);
        }
        return result;
    }

    /**
     * shortcut: 30초 뒤에는 시험 호출 수를 3건으로 제한하지 않고 열어 두되, 한 번이라도 실패하면 즉시 다시 차단한다.
     * 상태는 인스턴스 메모리에만 있음. 다중 인스턴스 장애 시연이 필요해지면 Resilience4j로 교체
     */
    private class Health {
        private int consecutiveFailures;
        private long openUntil;

        synchronized boolean isOpen() {
            return clock.millis() < openUntil;
        }

        synchronized void record(String channel, boolean success) {
            if (success) {
                consecutiveFailures = 0;
                openUntil = 0;
            } else if (++consecutiveFailures >= FAILURE_THRESHOLD) {
                openUntil = clock.millis() + OPEN_DURATION.toMillis();
                log.error("pg channel blocked channel={} consecutiveFailures={}", channel, consecutiveFailures);
            }
        }
    }
}
