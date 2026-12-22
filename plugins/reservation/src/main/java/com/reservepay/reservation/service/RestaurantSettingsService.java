package com.reservepay.reservation.service;

import com.reservepay.contracts.OperationLog;
import com.reservepay.contracts.SeatCounter;
import com.reservepay.core.common.Kst;
import com.reservepay.core.exception.ApiException;
import com.reservepay.core.exception.ErrorCode;
import com.reservepay.reservation.dto.RestaurantPolicyRequest;
import com.reservepay.reservation.dto.RestaurantSettingsResponse;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.ReservationErrors;
import com.reservepay.reservation.model.Restaurant;
import com.reservepay.reservation.model.SeatSlot;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사장님이 식당, 예약금 정책, 좌석을 설정한다 — 명세 6.4.
 * 정책은 덮어쓰지 않고 새 행으로 쌓는다. 주문은 만들 때의 값을 복사하므로 바꾼 정책은 이후 예약부터 적용된다
 */
@Service
public class RestaurantSettingsService {

    // 예약금 허용 범위: 0원 또는 1인당 5,000~100,000원, 1,000원 단위 (20.1 권장값)
    private static final int DEPOSIT_MIN = 5_000;
    private static final int DEPOSIT_MAX = 100_000;
    private static final int DEPOSIT_UNIT = 1_000;
    private static final int MAX_DAYS_PER_REQUEST = 62;

    private final RestaurantMapper restaurantMapper;
    private final OperationLog operationLog;
    private final RestaurantCache restaurantCache;
    private final SeatCounter seatCounter;

    public RestaurantSettingsService(RestaurantMapper restaurantMapper, OperationLog operationLog,
                                     RestaurantCache restaurantCache, ObjectProvider<SeatCounter> seatCounter) {
        this.restaurantMapper = restaurantMapper;
        this.operationLog = operationLog;
        this.restaurantCache = restaurantCache;
        this.seatCounter = seatCounter.getIfAvailable(() -> SeatCounter.NONE);
    }

    public RestaurantSettingsResponse find(Long ownerId) {
        return view(requireMine(ownerId));
    }

    @Transactional
    public RestaurantSettingsResponse register(Long ownerId, String name, RestaurantPolicyRequest policy) {
        validate(policy);
        Long id;
        try {
            id = restaurantMapper.insert(ownerId, name);
        } catch (DuplicateKeyException e) {
            throw new ApiException(ReservationErrors.RSV_2008);
        }
        savePolicy(ownerId, id, policy);
        AfterCommit.run(restaurantCache::evictList);
        return view(restaurantMapper.findById(id));
    }

    @Transactional
    public RestaurantSettingsResponse rename(Long ownerId, String name) {
        Restaurant restaurant = requireMine(ownerId);
        restaurantMapper.rename(restaurant.id(), name);
        operationLog.audit(ownerId, "RESTAURANT_RENAME", "RESTAURANT", restaurant.id().toString(),
                restaurant.name() + " -> " + name);
        AfterCommit.run(restaurantCache::evictList);
        return find(ownerId);
    }

    @Transactional
    public RestaurantSettingsResponse changePolicy(Long ownerId, RestaurantPolicyRequest policy) {
        validate(policy);
        savePolicy(ownerId, requireMine(ownerId).id(), policy);
        AfterCommit.run(restaurantCache::evictList);
        return find(ownerId);
    }

    /** 이미 있는 시간대와 지난 시각은 건너뛴다 */
    public Map<String, Object> createSlots(Long ownerId, LocalDate from, LocalDate to, List<LocalTime> times,
                                           int totalSeats) {
        Restaurant restaurant = requireMine(ownerId);
        if (to.isBefore(from) || to.isAfter(from.plusDays(MAX_DAYS_PER_REQUEST - 1))) {
            throw invalid("to", "시작일부터 " + MAX_DAYS_PER_REQUEST + "일 안의 날짜여야 합니다.");
        }
        Instant now = Instant.now();
        List<Instant> slotAts = from.datesUntil(to.plusDays(1))
                .flatMap(date -> times.stream().map(time -> date.atTime(time).atZone(Kst.ZONE).toInstant()))
                .filter(slotAt -> slotAt.isAfter(now)).distinct().toList();
        int created = slotAts.isEmpty() ? 0 : restaurantMapper.insertSlots(restaurant.id(), slotAts, totalSeats);
        from.datesUntil(to.plusDays(1)).forEach(date -> restaurantCache.evictSlots(restaurant.id(), date));
        return Map.of("created", created, "skipped", from.datesUntil(to.plusDays(1)).count() * times.size() - created);
    }

    public Map<String, Object> changeSeats(Long ownerId, Long slotId, int totalSeats) {
        Restaurant restaurant = requireMine(ownerId);
        SeatSlot slot = restaurantMapper.findSlotById(slotId);
        if (slot == null || !slot.restaurantId().equals(restaurant.id())) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        if (restaurantMapper.updateTotalSeats(slotId, restaurant.id(), totalSeats) == 0) {
            throw new ApiException(ReservationErrors.RSV_2009);
        }
        restaurantCache.evictSlots(restaurant.id(), Kst.dateOf(slot.slotAt()));
        seatCounter.reset(slotId); // 다음 요청이 바뀐 좌석 수로 다시 채운다
        return Map.of("slotId", slotId, "totalSeats", totalSeats);
    }

    private void savePolicy(Long ownerId, Long restaurantId, RestaurantPolicyRequest policy) {
        restaurantMapper.insertPolicy(restaurantId, policy.depositPerPerson(), policy.autoPayEnabled());
        operationLog.audit(ownerId, "POLICY_CHANGE", "RESTAURANT", restaurantId.toString(),
                "예약금 " + policy.depositPerPerson() + "원, 자동결제 "
                        + (policy.autoPayEnabled() ? "사용" : "사용 안 함"));
    }

    static void validate(RestaurantPolicyRequest policy) {
        int deposit = policy.depositPerPerson();
        if (deposit != 0 && (deposit < DEPOSIT_MIN || deposit > DEPOSIT_MAX || deposit % DEPOSIT_UNIT != 0)) {
            throw invalid("depositPerPerson", "0원이거나 5,000원~100,000원 사이의 1,000원 단위여야 합니다.");
        }
    }

    private RestaurantSettingsResponse view(Restaurant restaurant) {
        return RestaurantSettingsResponse.of(restaurant, restaurantMapper.findCurrentPolicy(restaurant.id()));
    }

    private Restaurant requireMine(Long ownerId) {
        Restaurant restaurant = restaurantMapper.findByOwner(ownerId);
        if (restaurant == null) {
            throw new ApiException(ErrorCode.COM_0004);
        }
        return restaurant;
    }

    private static ApiException invalid(String field, String message) {
        return new ApiException(ErrorCode.COM_0001, Map.of(field, message));
    }
}
