package io.github.rezaandwenhao.orders.data;

/** A stored order. Distance is in meters; status is UNASSIGNED or TAKEN. */
public record Order(long id, int distance, String status) {
}
