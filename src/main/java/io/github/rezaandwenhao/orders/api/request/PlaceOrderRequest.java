package io.github.rezaandwenhao.orders.api.request;

import java.util.List;

/** Each point is exactly two strings: latitude, longitude. */
public record PlaceOrderRequest(List<String> origin, List<String> destination) {
}
