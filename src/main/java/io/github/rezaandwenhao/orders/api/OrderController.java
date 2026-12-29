package io.github.rezaandwenhao.orders.api;

import io.github.rezaandwenhao.orders.api.request.PlaceOrderRequest;
import io.github.rezaandwenhao.orders.api.request.TakeOrderRequest;
import io.github.rezaandwenhao.orders.api.response.OrderResponse;
import io.github.rezaandwenhao.orders.api.response.TakeOrderResponse;
import io.github.rezaandwenhao.orders.service.OrderService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "produces" makes Spring refuse a caller that does not accept JSON before an order is changed, not
 * after.
 */
@RestController
@RequestMapping(path = "/orders", produces = MediaType.APPLICATION_JSON_VALUE)
public class OrderController {

    private static final int MAX_LIMIT = 1000;

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    OrderResponse place(@RequestBody PlaceOrderRequest request) {
        var origin = CoordinatesParser.parse("origin", request.origin());
        var destination = CoordinatesParser.parse("destination", request.destination());
        return OrderResponse.from(orders.place(origin, destination));
    }

    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    TakeOrderResponse take(@PathVariable long id, @Valid @RequestBody TakeOrderRequest request) {
        orders.take(id);
        return new TakeOrderResponse("SUCCESS");
    }

    @GetMapping
    List<OrderResponse> list(
            @RequestParam @Min(1) int page, @RequestParam @Min(1) @Max(MAX_LIMIT) int limit) {
        return orders.list(page, limit).stream().map(OrderResponse::from).toList();
    }
}
