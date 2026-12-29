package io.github.rezaandwenhao.orders.api;

import java.util.List;

/** Each point is exactly two strings: latitude, longitude. */
record PlaceOrderRequest(List<String> origin, List<String> destination) {
}
