package io.github.rezaandwenhao.orders.api;

import io.github.rezaandwenhao.orders.api.request.PlaceOrderRequest;
import io.github.rezaandwenhao.orders.api.request.TakeOrderRequest;
import io.github.rezaandwenhao.orders.api.response.OrderResponse;
import io.github.rezaandwenhao.orders.api.response.TakeOrderResponse;
import io.github.rezaandwenhao.orders.maps.Coordinates;
import io.github.rezaandwenhao.orders.service.OrderService;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * "produces" makes Spring refuse a caller that does not accept JSON before an order is changed, not
 * after.
 */
@RestController
@RequestMapping(path = "/orders", produces = MediaType.APPLICATION_JSON_VALUE)
public class OrderController {

    private static final int MAX_LIMIT = 1000;

    private static final int MAX_LATITUDE = 90;

    private static final int MAX_LONGITUDE = 180;

    private static final String DECIMAL_DEGREES = "-?\\d{1,3}(\\.\\d{1,30})?";

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    OrderResponse place(@RequestBody PlaceOrderRequest request) {
        return OrderResponse.from(
                orders.place(
                        coordinates("origin", request.origin()),
                        coordinates("destination", request.destination())));
    }

    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    TakeOrderResponse take(@PathVariable String id, @RequestBody TakeOrderRequest request) {
        long orderId = wholeNumber("id", id, 0, Long.MAX_VALUE);
        if (!"TAKEN".equals(request.status())) {
            throw badRequest("status must be TAKEN");
        }
        orders.take(orderId);
        return new TakeOrderResponse("SUCCESS");
    }

    @GetMapping
    List<OrderResponse> list(@RequestParam String page, @RequestParam String limit) {
        int pageNumber = (int) wholeNumber("page", page, 1, Integer.MAX_VALUE);
        int pageSize = (int) wholeNumber("limit", limit, 1, MAX_LIMIT);
        return orders.list(pageNumber, pageSize).stream().map(OrderResponse::from).toList();
    }

    private static Coordinates coordinates(String name, List<String> pair) {
        if (pair == null || pair.size() != 2) {
            throw badRequest(
                    name + " must be an array of exactly two strings: latitude, longitude");
        }
        return new Coordinates(
                degrees(name + " latitude", pair.get(0), MAX_LATITUDE),
                degrees(name + " longitude", pair.get(1), MAX_LONGITUDE));
    }

    private static BigDecimal degrees(String name, String value, int max) {
        if (value != null && value.matches(DECIMAL_DEGREES)) {
            var degrees = new BigDecimal(value);
            if (degrees.abs().compareTo(BigDecimal.valueOf(max)) <= 0) {
                return degrees;
            }
        }
        throw badRequest("%s must be a decimal number from -%d to %d".formatted(name, max, max));
    }

    /** Checks the text itself: Spring's own conversion reads "1 2" as 12 and accepts hex. */
    private static long wholeNumber(String name, String value, long min, long max) {
        if (value.matches("\\d+")) {
            try {
                long number = Long.parseLong(value);
                if (number >= min && number <= max) {
                    return number;
                }
            } catch (NumberFormatException ex) {
                // too large for a long, so it is rejected below
            }
        }
        throw badRequest("%s must be a whole number from %d to %d".formatted(name, min, max));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
