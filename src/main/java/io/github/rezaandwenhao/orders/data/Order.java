package io.github.rezaandwenhao.orders.data;

/** An order as clients see it. Distance is in meters; status is UNASSIGNED or TAKEN. */
public record Order(long id, int distance, String status) {
}
