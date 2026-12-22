package com.reservepay.reservation.service;

import com.reservepay.contracts.Cache;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 식당 목록과 예약 가능 시간대 캐시 — 명세 8장.
 * 남은 좌석 수는 여기에 담지 않고 좌석 카운터에서 읽는다. 캐시를 쓸 수 없으면 매번 DB에서 읽는다
 */
@Component
public class RestaurantCache {

    private static final Logger log = LoggerFactory.getLogger(RestaurantCache.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Duration LIST_TTL = Duration.ofMinutes(10);  // ±10% 무작위. 한꺼번에 만료되지 않게 함
    private static final Duration SLOTS_TTL = Duration.ofMinutes(1);
    private static final String LIST_KEY = "restaurants";

    private final Cache cache;

    public RestaurantCache(ObjectProvider<Cache> cache) {
        this.cache = cache.getIfAvailable(() -> Cache.NONE);
    }

    /** reservedCount는 캐시에 넣은 때의 값이라 카운터가 없을 때만 쓴다 */
    public record SlotRow(long id, String slotAt, int totalSeats, int reservedCount) {}

    /** fromDb: 이번 요청에서 DB를 읽어 만든 값인지 */
    public record Slots(List<SlotRow> rows, boolean fromDb) {}

    public List<Map<String, Object>> list(Supplier<List<Map<String, Object>>> loader) {
        Optional<List<Map<String, Object>>> cached = read(LIST_KEY, new TypeReference<>() {});
        if (cached.isPresent()) {
            return cached.get();
        }
        List<Map<String, Object>> loaded = loader.get();
        double jitter = 0.9 + ThreadLocalRandom.current().nextDouble() * 0.2;
        write(LIST_KEY, loaded, Duration.ofMillis((long) (LIST_TTL.toMillis() * jitter)));
        return loaded;
    }

    public Slots slots(Long restaurantId, LocalDate date, Supplier<List<SlotRow>> loader) {
        String key = slotsKey(restaurantId, date);
        Optional<List<SlotRow>> cached = read(key, new TypeReference<>() {});
        if (cached.isPresent()) {
            return new Slots(cached.get(), false);
        }
        List<SlotRow> loaded = loader.get();
        write(key, loaded, SLOTS_TTL);
        return new Slots(loaded, true);
    }

    public void evictList() {
        cache.evict(LIST_KEY);
    }

    public void evictSlots(Long restaurantId, LocalDate date) {
        cache.evict(slotsKey(restaurantId, date));
    }

    private static String slotsKey(Long restaurantId, LocalDate date) {
        return "slots:" + restaurantId + ":" + date;
    }

    private <T> Optional<T> read(String key, TypeReference<T> type) {
        try {
            Optional<String> json = cache.get(key);
            return json.isEmpty() ? Optional.empty() : Optional.of(MAPPER.readValue(json.get(), type));
        } catch (RuntimeException e) {
            log.warn("cache read failed key={}: {}", key, e.toString());
            return Optional.empty();
        }
    }

    private void write(String key, Object value, Duration ttl) {
        try {
            cache.put(key, MAPPER.writeValueAsString(value), ttl);
        } catch (RuntimeException e) {
            log.warn("cache write failed key={}: {}", key, e.toString());
        }
    }
}
