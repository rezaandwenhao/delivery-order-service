package io.github.rezaandwenhao.orders.service;

import io.github.rezaandwenhao.orders.data.Order;
import io.github.rezaandwenhao.orders.data.OrderRepository;
import io.github.rezaandwenhao.orders.maps.Coordinates;
import io.github.rezaandwenhao.orders.maps.GoogleMapsClient;
import io.github.rezaandwenhao.orders.service.OrderException.Reason;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class OrderService {

    private final GoogleMapsClient maps;

    private final OrderRepository orders;

    public OrderService(GoogleMapsClient maps, OrderRepository orders) {
        this.maps = maps;
        this.orders = orders;
    }

    /** Not transactional: a slow Google call must not hold a database connection. */
    public Order place(Coordinates origin, Coordinates destination) {
        int distance = maps.distanceInMeters(origin, destination);
        return orders.insert(
                origin.latitude(),
                origin.longitude(),
                destination.latitude(),
                destination.longitude(),
                distance);
    }

    public void take(long id) {
        if (orders.take(id)) {
            return;
        }
        if (orders.exists(id)) {
            throw new OrderException(Reason.ALREADY_TAKEN, "Order is already taken");
        }
        throw new OrderException(Reason.NOT_FOUND, "Order not found");
    }

    /** Pages start at 1. */
    public List<Order> list(int page, int limit) {
        return orders.list((page - 1L) * limit, limit);
    }
}
