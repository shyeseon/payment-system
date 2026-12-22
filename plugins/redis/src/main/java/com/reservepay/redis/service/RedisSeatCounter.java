package com.reservepay.redis.service;

import com.reservepay.contracts.SeatCounter;
import io.lettuce.core.KeyValue;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntSupplier;
import org.springframework.stereotype.Component;

/**
 * 좌석 선점 카운터 — 명세 7장 2단계. 남은 좌석을 Redis에서 먼저 줄이고, 성공한 요청만 DB로 보낸다.
 * 카운터는 60초마다 사라져 DB 값으로 다시 채워진다. 서버가 선점 직후 멈춰 카운터만 줄어든 경우도 그때 바로잡힌다
 */
@Component
public class RedisSeatCounter implements SeatCounter {

    private static final long TTL_SECONDS = 60;
    private static final long MISSING = -1;

    /** 카운터가 없으면 -1, 남은 좌석이 충분하면 줄이고 1, 모자라면 0 */
    private static final String HOLD = """
            local v = redis.call('GET', KEYS[1])
            if not v then return -1 end
            if tonumber(v) >= tonumber(ARGV[1]) then
              redis.call('DECRBY', KEYS[1], ARGV[1])
              return 1
            end
            return 0
            """;

    /** 카운터가 있을 때만 돌려준다. 없으면 다음 요청이 DB 값으로 채운다 */
    private static final String RELEASE = """
            if redis.call('EXISTS', KEYS[1]) == 1 then
              return redis.call('INCRBY', KEYS[1], ARGV[1])
            end
            return -1
            """;

    private final RedisConnector redis;
    private final Object[] loadLocks = new Object[64];

    public RedisSeatCounter(RedisConnector redis) {
        this.redis = redis;
        for (int i = 0; i < loadLocks.length; i++) {
            loadLocks[i] = new Object();
        }
    }

    @Override
    public Hold tryHold(long slotId, int count, IntSupplier remainingInDb) {
        Optional<Long> result = hold(slotId, count);
        if (result.isPresent() && result.get() == MISSING) {
            // 같은 서버에서 동시에 온 요청이 모두 DB를 읽지 않게 한 요청만 채운다
            synchronized (loadLocks[(int) Math.floorMod(slotId, (long) loadLocks.length)]) {
                result = hold(slotId, count);
                if (result.isPresent() && result.get() == MISSING) {
                    int remaining = remainingInDb.getAsInt();
                    if (remaining < 0) {
                        return Hold.UNAVAILABLE;
                    }
                    seed(slotId, remaining);
                    result = hold(slotId, count);
                }
            }
        }
        if (result.isEmpty() || result.get() == MISSING) {
            return Hold.UNAVAILABLE;
        }
        return result.get() == 1 ? Hold.HELD : Hold.FULL;
    }

    @Override
    public void release(long slotId, int count) {
        redis.run(c -> c.<Long>eval(RELEASE, ScriptOutputType.INTEGER, new String[] {key(slotId)},
                Integer.toString(count)));
    }

    @Override
    public void reset(long slotId) {
        redis.run(c -> c.del(key(slotId)));
    }

    @Override
    public Map<Long, Integer> remaining(Collection<Long> slotIds) {
        if (slotIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = List.copyOf(slotIds);
        String[] keys = ids.stream().map(RedisSeatCounter::key).toArray(String[]::new);
        Map<Long, Integer> remaining = new HashMap<>();
        redis.run(c -> c.mget(keys)).ifPresent(values -> {
            for (int i = 0; i < ids.size(); i++) {
                KeyValue<String, String> value = values.get(i);
                if (value.hasValue()) {
                    remaining.put(ids.get(i), Integer.parseInt(value.getValue()));
                }
            }
        });
        return remaining;
    }

    @Override
    public void seed(long slotId, int remaining) {
        redis.run(c -> String.valueOf(c.set(key(slotId), Integer.toString(remaining),
                SetArgs.Builder.nx().ex(TTL_SECONDS))));
    }

    private Optional<Long> hold(long slotId, int count) {
        return redis.run(c -> c.<Long>eval(HOLD, ScriptOutputType.INTEGER, new String[] {key(slotId)},
                Integer.toString(count)));
    }

    private static String key(long slotId) {
        return RedisConnector.SEAT_PREFIX + slotId;
    }
}
