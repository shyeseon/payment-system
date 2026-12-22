package com.reservepay.operation.service;

import com.reservepay.contracts.StatusSource;
import com.reservepay.contracts.StatusSource.Feature;
import com.reservepay.contracts.StatusSource.Metric;
import com.reservepay.operation.mapper.OperationMapper;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 플러그인이 알린 상태를 모아 기능 상태, 지표, 경보로 쓴다 — 명세 9.5, 9.6, 15.
 * 경보 기준은 명세에 없어 출발값으로 둔 것이다
 */
@Service
public class StatusService {

    private static final Logger log = LoggerFactory.getLogger(StatusService.class);
    private static final long FEATURE_CACHE_MILLIS = 3_000;   // 공개 주소라 호출마다 DB를 읽지 않게 함
    private static final long REVIEW_WAIT_ALERT_MINUTES = 30;
    private static final long SERVER_ERROR_ALERT_PER_MINUTE = 10;
    private static final long DB_WAITING_ALERT = 5;

    private final List<StatusSource> sources;
    private final OperationMapper operationMapper;
    private final OperationService operationService;
    private final ErrorCounter errorCounter;
    private final DataSource dataSource;

    private volatile List<Feature> cachedFeatures = List.of();
    private volatile long cachedAt;
    private long[] waitingPeak = new long[2];   // {분, 그 분의 최댓값}
    private long previousWaitingPeak;

    public StatusService(List<StatusSource> sources, OperationMapper operationMapper,
                         OperationService operationService, ErrorCounter errorCounter, DataSource dataSource) {
        this.sources = sources;
        this.operationMapper = operationMapper;
        this.operationService = operationService;
        this.errorCounter = errorCounter;
        this.dataSource = dataSource;
    }

    public record Snapshot(Instant checkedAt, List<Feature> features) {}

    public Snapshot features(boolean fresh) {
        long now = System.currentTimeMillis();
        if (fresh || now - cachedAt > FEATURE_CACHE_MILLIS) {
            List<Feature> features = new ArrayList<>();
            for (StatusSource source : sources) {
                features.addAll(source.features());
            }
            cachedFeatures = features;
            cachedAt = now;
        }
        return new Snapshot(Instant.ofEpochMilli(cachedAt), cachedFeatures);
    }

    public List<Metric> allMetrics() {
        List<Metric> metrics = ownMetrics();
        for (StatusSource source : sources) {
            metrics.addAll(source.metrics());
        }
        return metrics;
    }

    /** 운영 플러그인이 직접 재는 지표 */
    private List<Metric> ownMetrics() {
        List<Metric> metrics = new ArrayList<>();
        metrics.add(new Metric("manualReview.open", operationMapper.countOpenReviews(), null, "수동 확인 큐에 열려 있는 건수"));
        metrics.add(new Metric("manualReview.oldestMinutes", operationMapper.oldestOpenReviewMinutes(),
                REVIEW_WAIT_ALERT_MINUTES, "가장 오래 기다린 수동 확인 건의 대기 시간(분)"));
        metrics.add(new Metric("error.serverErrorsLastMinute", errorCounter.serverErrorsLastMinute(),
                SERVER_ERROR_ALERT_PER_MINUTE, "직전 1분 동안의 5xx 응답 수"));
        HikariPoolMXBean pool = pool();
        if (pool != null) {
            metrics.add(new Metric("db.pool.active", pool.getActiveConnections(), null, "사용 중인 DB 커넥션"));
            metrics.add(new Metric("db.pool.waiting", pool.getThreadsAwaitingConnection(), null, "커넥션을 기다리는 요청"));
            metrics.add(new Metric("db.pool.waitingPeak", waitingPeak(), DB_WAITING_ALERT,
                    "이번 분과 직전 1분 동안 커넥션을 기다린 요청의 최댓값"));
        }
        return metrics;
    }

    /** 순간값은 금방 사라져서 최댓값을 따로 잡아 둔다 */
    @Scheduled(fixedRate = 200)
    public void samplePool() {
        HikariPoolMXBean pool = pool();
        if (pool != null) {
            recordWaiting(pool.getThreadsAwaitingConnection());
        }
    }

    /** 기준을 넘은 지표는 경보를 올리고, 내려오면 닫는다 */
    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void checkAlerts() {
        try {
            for (Metric metric : allMetrics()) {
                if (metric.alertAt() == null) {
                    continue;
                }
                String key = "metric." + metric.name();
                if (metric.value() >= metric.alertAt()) {
                    operationService.alert(key, metric.description() + ": " + metric.value()
                            + " (기준 " + metric.alertAt() + ")");
                } else {
                    operationService.resolveAlert(key);
                }
            }
        } catch (Exception e) {
            log.warn("alert check failed", e);
        }
    }

    private synchronized void recordWaiting(long waiting) {
        rollWaiting();
        waitingPeak[1] = Math.max(waitingPeak[1], waiting);
    }

    private synchronized long waitingPeak() {
        rollWaiting();
        return Math.max(waitingPeak[1], previousWaitingPeak);
    }

    private void rollWaiting() {
        long minute = System.currentTimeMillis() / 60_000;
        if (waitingPeak[0] != minute) {
            previousWaitingPeak = waitingPeak[0] == minute - 1 ? waitingPeak[1] : 0;
            waitingPeak = new long[] {minute, 0};
        }
    }

    private HikariPoolMXBean pool() {
        return dataSource instanceof HikariDataSource hikari ? hikari.getHikariPoolMXBean() : null;
    }
}
