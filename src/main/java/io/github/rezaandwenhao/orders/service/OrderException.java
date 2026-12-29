package io.github.rezaandwenhao.orders.service;

/**
 * An order request that cannot be completed. The API layer decides the HTTP status for each reason.
 */
public class OrderException extends RuntimeException {

    public enum Reason {
        NOT_FOUND,
        ALREADY_TAKEN,
        NO_ROUTE,
        DISTANCE_UNAVAILABLE
    }

    private final Reason reason;

    public OrderException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
