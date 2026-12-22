package com.reservepay.core.common;

import java.time.Clock;
import java.time.Duration;

/**
 * 서킷 브레이커. 연속 실패가 임계값에 닿으면 막고, 정해진 시간이 지나면 시험 호출 몇 건만 통과시킨다.
 * 시험 호출이 모두 성공하면 다시 열고, 하나라도 실패하면 다시 막는다. 상태는 서버 메모리에만 있다
 */
public final class CircuitBreaker {

    public enum State { CLOSED, OPEN, HALF_OPEN }

    /** 상태가 바뀔 때 불린다. 잠금 밖에서 부르므로 DB에 기록해도 된다 */
    public interface Listener {
        void changed(String name, State from, State to);
    }

    private final String name;
    private final int failureThreshold;
    private final long openMillis;
    private final int trialCalls;
    private final Clock clock;
    private final Listener listener;

    private State state = State.CLOSED;
    private int consecutiveFailures;
    private long since;          // 지금 상태가 된 시각
    private int trialPermits;    // 남은 시험 호출
    private int trialSuccesses;

    public CircuitBreaker(String name, int failureThreshold, Duration openDuration, int trialCalls, Clock clock,
                          Listener listener) {
        this.name = name;
        this.failureThreshold = failureThreshold;
        this.openMillis = openDuration.toMillis();
        this.trialCalls = trialCalls;
        this.clock = clock;
        this.listener = listener;
    }

    /** 호출해도 되는지만 본다. 시험 호출 수를 쓰지 않는다 */
    public boolean allows() {
        State before;
        boolean allowed;
        State after;
        synchronized (this) {
            before = state;
            refresh();
            allowed = state == State.CLOSED || (state == State.HALF_OPEN && trialPermits > 0);
            after = state;
        }
        notifyIfChanged(before, after);
        return allowed;
    }

    /** 호출 허가를 받는다. 시험 중이면 남은 시험 호출을 하나 쓴다 */
    public boolean tryAcquire() {
        State before;
        boolean acquired;
        State after;
        synchronized (this) {
            before = state;
            refresh();
            if (state == State.HALF_OPEN && trialPermits > 0) {
                trialPermits--;
                acquired = true;
            } else {
                acquired = state == State.CLOSED;
            }
            after = state;
        }
        notifyIfChanged(before, after);
        return acquired;
    }

    public void record(boolean success) {
        State before;
        State after;
        synchronized (this) {
            before = state;
            refresh();
            if (state == State.CLOSED) {
                consecutiveFailures = success ? 0 : consecutiveFailures + 1;
                if (consecutiveFailures >= failureThreshold) {
                    move(State.OPEN);
                }
            } else if (state == State.HALF_OPEN) {
                if (!success) {
                    move(State.OPEN);
                } else if (++trialSuccesses >= trialCalls) {
                    move(State.CLOSED);
                }
            }
            // OPEN: 막히기 전에 시작한 호출의 늦은 결과라 세지 않는다
            after = state;
        }
        notifyIfChanged(before, after);
    }

    public State state() {
        State before;
        State after;
        synchronized (this) {
            before = state;
            refresh();
            after = state;
        }
        notifyIfChanged(before, after);
        return after;
    }

    private void refresh() {
        long now = clock.millis();
        if (state == State.OPEN && now - since >= openMillis) {
            move(State.HALF_OPEN);
        } else if (state == State.HALF_OPEN && trialPermits == 0 && now - since >= openMillis) {
            // 시험 호출의 결과가 끝내 오지 않았다. 다시 시험할 수 있게 채운다
            trialPermits = trialCalls;
            trialSuccesses = 0;
            since = now;
        }
    }

    private void move(State next) {
        state = next;
        since = clock.millis();
        consecutiveFailures = 0;
        trialPermits = next == State.HALF_OPEN ? trialCalls : 0;
        trialSuccesses = 0;
    }

    private void notifyIfChanged(State before, State after) {
        if (before != after && listener != null) {
            listener.changed(name, before, after);
        }
    }
}
