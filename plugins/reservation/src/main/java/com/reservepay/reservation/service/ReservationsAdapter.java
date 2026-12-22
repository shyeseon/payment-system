package com.reservepay.reservation.service;

import com.reservepay.contracts.OrderStatus;
import com.reservepay.contracts.Reservations;
import com.reservepay.contracts.SeatCounter;
import com.reservepay.reservation.mapper.OrderMapper;
import com.reservepay.reservation.mapper.RestaurantMapper;
import com.reservepay.reservation.model.Order;
import com.reservepay.reservation.model.Restaurant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** 다른 플러그인에 주문과 식당을 제공한다 */
@Component
public class ReservationsAdapter implements Reservations {

    private final OrderMapper orderMapper;
    private final RestaurantMapper restaurantMapper;
    private final SeatCounter seatCounter;

    public ReservationsAdapter(OrderMapper orderMapper, RestaurantMapper restaurantMapper,
                               ObjectProvider<SeatCounter> seatCounter) {
        this.orderMapper = orderMapper;
        this.restaurantMapper = restaurantMapper;
        this.seatCounter = seatCounter.getIfAvailable(() -> SeatCounter.NONE);
    }

    @Override
    public OrderInfo findOrder(Long orderId) {
        Order order = orderMapper.findById(orderId);
        return order == null ? null : toInfo(order);
    }

    @Override
    public RestaurantInfo findRestaurant(Long restaurantId) {
        return toInfo(restaurantMapper.findById(restaurantId));
    }

    @Override
    public RestaurantInfo findRestaurantByOwner(Long ownerMemberId) {
        return toInfo(restaurantMapper.findByOwner(ownerMemberId));
    }

    @Override
    public boolean confirmPaid(Long orderId) {
        return orderMapper.transition(orderId, OrderStatus.PENDING_PAYMENT, OrderStatus.CONFIRMED) > 0;
    }

    @Override
    public boolean failPayment(Long orderId) {
        if (orderMapper.transition(orderId, OrderStatus.PENDING_PAYMENT, OrderStatus.PAYMENT_FAILED) == 0) {
            return false;
        }
        Order order = orderMapper.findById(orderId);
        restaurantMapper.releaseSeats(order.seatSlotId(), order.headcount());
        AfterCommit.run(() -> seatCounter.release(order.seatSlotId(), order.headcount()));
        return true;
    }

    static OrderInfo toInfo(Order order) {
        return new OrderInfo(order.id(), order.memberId(), order.restaurantId(), order.feeRateBps(),
                Boolean.TRUE.equals(order.autoPay()), order.status());
    }

    private static RestaurantInfo toInfo(Restaurant restaurant) {
        return restaurant == null ? null
                : new RestaurantInfo(restaurant.id(), restaurant.ownerMemberId(), restaurant.name());
    }
}
