package com.reservepay.payment.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.core.common.CircuitBreaker;
import com.reservepay.core.common.CircuitBreaker.State;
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
    private static final int FAILURE_THRESHOLD = 5;   // 연속 5회 실패 시 차단 (9.2)
    private static final int TRIAL_CALLS = 3;         // 다시 열기 전 시험 호출 3건 (9.2)

    private final Map<String, PgClient> clients = new HashMap<>();
    private final Map<String, CircuitBreaker> breakers = new HashMap<>();
    private final List<String> priority;

    @Autowired
    public PgRouter(List<PgClient> clients, @Value("${reservepay.pg.channels}") List<String> priority,
                    @Value("${reservepay.pg.circuit-open-seconds:30}") long openSeconds, OperationLog operationLog) {
        this(clients, priority, Clock.systemUTC(), Duration.ofSeconds(openSeconds), operationLog);
    }

    PgRouter(List<PgClient> clients, List<String> priority, Clock clock) {
        this(clients, priority, clock, Duration.ofSeconds(30), null);
    }

    private PgRouter(List<PgClient> clients, List<String> priority, Clock clock, Duration openDuration,
                     OperationLog operationLog) {
        this.priority = priority.stream().map(String::trim).toList();
        clients.forEach(c -> {
            this.clients.put(c.channel(), c);
            this.breakers.put(c.channel(), new CircuitBreaker(c.channel(), FAILURE_THRESHOLD, openDuration,
                    TRIAL_CALLS, clock, (channel, from, to) -> onStateChange(operationLog, channel, from, to)));
        });
        if (this.priority.isEmpty() || !this.clients.keySet().containsAll(this.priority)) {
            throw new IllegalStateException("reservepay.pg.channels=" + priority
                    + " 중 구현체가 없는 채널이 있음. 사용 가능: " + this.clients.keySet());
        }
    }

    /** 상태 변화는 기록한다 (9.2). 막히면 경보를 올리고 다시 열리면 닫는다 */
    private static void onStateChange(OperationLog operationLog, String channel, State from, State to) {
        log.warn("pg circuit channel={} {} -> {}", channel, from, to);
        if (operationLog == null) {
            return;
        }
        if (to == State.OPEN && from == State.CLOSED) {
            operationLog.alert("pg.circuit." + channel, "PG 채널 " + channel + " 연속 실패로 새 결제 차단");
        } else if (to == State.CLOSED) {
            operationLog.resolveAlert("pg.circuit." + channel);
        }
    }

    /** 새 결제·카드 등록에 쓸 채널. 필요한 기능을 지원하는 채널이 아예 없는 것과 잠시 막힌 것을 구분해 알린다 */
    public PgClient forNewPayment(Set<Capability> required) {
        if (priority.stream().noneMatch(c -> clients.get(c).capabilities().containsAll(required))) {
            throw new ApiException(PaymentErrors.PAY_3011);
        }
        return findAvailable(required).orElseThrow(() -> new ApiException(PaymentErrors.PAY_3009));
    }

    /**
     * 우선순위 순으로, 필요한 기능을 모두 지원하고 차단되지 않은 첫 채널 — 명세 6.3.
     * 시험 중인 채널은 고를 때마다 시험 호출을 하나 쓴다. 다 쓰면 결과가 나올 때까지 다음 채널로 넘어간다
     */
    public Optional<PgClient> findAvailable(Set<Capability> required) {
        return priority.stream().map(clients::get)
                .filter(c -> c.capabilities().containsAll(required))
                .filter(c -> breakers.get(c.channel()).tryAcquire()).findFirst();
    }

    /** 지금 새 결제를 받을 수 있는 채널. 시험 호출을 쓰지 않고 보기만 한다 */
    public List<PgClient> open() {
        return priority.stream().filter(c -> breakers.get(c).allows()).map(clients::get).toList();
    }

    public List<PgClient> configured() {
        return priority.stream().map(clients::get).toList();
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
        CircuitBreaker breaker = breakers.get(channel);
        if (breaker != null) {
            breaker.record(result.status() != PgClient.PgStatus.UNKNOWN);
        }
        return result;
    }
}
