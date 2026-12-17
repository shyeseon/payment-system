package com.reservepay.reservation.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.reservepay.core.exception.ApiException;
import com.reservepay.reservation.dto.RestaurantPolicyRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RestaurantSettingsServiceTest {

    @ParameterizedTest
    @ValueSource(ints = {0, 5_000, 100_000})
    void 허용하는_예약금(int deposit) {
        assertDoesNotThrow(() -> RestaurantSettingsService.validate(new RestaurantPolicyRequest(deposit, true)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1_000, 4_000, 5_500, 101_000})
    void 허용하지_않는_예약금(int deposit) {
        ApiException e = assertThrows(ApiException.class,
                () -> RestaurantSettingsService.validate(new RestaurantPolicyRequest(deposit, true)));
        assertEquals("COM-0001", e.errorCode.code());
    }
}
