package com.reservepay.reservation.dto;

import com.reservepay.reservation.model.Restaurant;
import com.reservepay.reservation.model.RestaurantPolicy;

public record RestaurantSettingsResponse(Long restaurantId, String name, Integer depositPerPerson,
                                         Boolean autoPayEnabled) {

    public static RestaurantSettingsResponse of(Restaurant restaurant, RestaurantPolicy policy) {
        return new RestaurantSettingsResponse(restaurant.id(), restaurant.name(), policy.depositPerPerson(),
                policy.autoPayEnabled());
    }
}
