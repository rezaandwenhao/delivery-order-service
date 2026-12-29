package io.github.rezaandwenhao.orders.data;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {

    private final JdbcClient jdbc;

    public OrderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Order insert(
            BigDecimal originLatitude,
            BigDecimal originLongitude,
            BigDecimal destinationLatitude,
            BigDecimal destinationLongitude,
            int distance) {
        var key = new GeneratedKeyHolder();
        jdbc.sql(
                        """
                        INSERT INTO orders
                            (origin_latitude, origin_longitude, destination_latitude, destination_longitude, distance)
                        VALUES (?, ?, ?, ?, ?)
                        """)
                .params(
                        originLatitude,
                        originLongitude,
                        destinationLatitude,
                        destinationLongitude,
                        distance)
                .update(key);
        return new Order(key.getKey().longValue(), distance, "UNASSIGNED");
    }

    /**
     * Takes the order if it is still free. The check and the change are one statement, so when
     * several clients try at once, MySQL lets exactly one of them succeed.
     *
     * @return false if the order is already taken or does not exist
     */
    public boolean take(long id) {
        int updated =
                jdbc.sql(
                                "UPDATE orders SET status = 'TAKEN' WHERE id = ? AND status = 'UNASSIGNED'")
                        .param(id)
                        .update();
        return updated == 1;
    }

    public boolean exists(long id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM orders WHERE id = ?)")
                .param(id)
                .query(Boolean.class)
                .single();
    }

    public List<Order> list(long offset, int limit) {
        return jdbc.sql("SELECT id, distance, status FROM orders ORDER BY id LIMIT ? OFFSET ?")
                .params(limit, offset)
                .query(Order.class)
                .list();
    }
}
