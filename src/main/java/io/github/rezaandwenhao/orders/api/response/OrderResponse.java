package io.github.rezaandwenhao.orders.api.response;

import io.github.rezaandwenhao.orders.data.Order;

/** An order as clients see it. Distance is in meters. */
public record OrderResponse(long id, int distance, String status) {

    public static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.distance(), order.status());
    }
}
