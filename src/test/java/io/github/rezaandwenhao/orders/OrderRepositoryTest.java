package io.github.rezaandwenhao.orders;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rezaandwenhao.orders.data.Order;
import io.github.rezaandwenhao.orders.data.OrderRepository;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Runs against real MySQL. Not transactional: the race test needs committed rows. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderRepositoryTest {

    @Autowired
    OrderRepository orders;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void deleteOrders() {
        jdbc.sql("DELETE FROM orders").update();
    }

    @Test
    void insertsAnUnassignedOrder() {
        Order order = insert(772);

        assertThat(order.id()).isPositive();
        assertThat(order).isEqualTo(new Order(order.id(), 772, "UNASSIGNED"));
        assertThat(orders.list(0, 10)).containsExactly(order);
    }

    @Test
    void storesEachCoordinateInItsOwnColumn() {
        long id = insert(772).id();

        assertThat(jdbc.sql("SELECT * FROM orders WHERE id = ?")
                        .param(id)
                        .query()
                        .singleRow())
                .containsEntry("origin_latitude", new BigDecimal("22.319300"))
                .containsEntry("origin_longitude", new BigDecimal("114.169400"))
                .containsEntry("destination_latitude", new BigDecimal("-33.868800"))
                .containsEntry("destination_longitude", new BigDecimal("-151.209300"));
    }

    @Test
    void takesAnOrderOnlyOnce() {
        Order order = insert(772);
        Order other = insert(10);

        assertThat(orders.take(order.id())).isTrue();
        assertThat(orders.take(order.id())).isFalse();
        assertThat(orders.list(0, 10)).containsExactly(new Order(order.id(), 772, "TAKEN"), other);
    }

    @Test
    void doesNotTakeAMissingOrder() {
        long missingId = insert(772).id() + 1;

        assertThat(orders.take(missingId)).isFalse();
        assertThat(orders.exists(missingId)).isFalse();
        assertThat(orders.exists(missingId - 1)).isTrue();
    }

    @Test
    void listsOnePageInIdOrder() {
        Order first = insert(1);
        Order second = insert(2);
        Order third = insert(3);

        assertThat(orders.list(0, 2)).containsExactly(first, second);
        assertThat(orders.list(2, 2)).containsExactly(third);
        assertThat(orders.list(Integer.MAX_VALUE + 1L, 2)).isEmpty();
    }

    @Test
    @Timeout(value = 60, threadMode = ThreadMode.SEPARATE_THREAD)
    void letsExactlyOneOfManySimultaneousClientsTakeAnOrder() throws Exception {
        int clients = 20;
        long id = insert(772).id();
        var startTogether = new CyclicBarrier(clients);
        Callable<Boolean> client = () -> {
            startTogether.await(10, TimeUnit.SECONDS);
            return orders.take(id);
        };

        int successes = 0;
        try (var pool = Executors.newFixedThreadPool(clients)) {
            for (var result : pool.invokeAll(Collections.nCopies(clients, client), 30, TimeUnit.SECONDS)) {
                if (result.get()) {
                    successes++;
                }
            }
        }

        assertThat(successes).isEqualTo(1);
        assertThat(orders.list(0, 10)).containsExactly(new Order(id, 772, "TAKEN"));
    }

    private Order insert(int distance) {
        return orders.insert(
                new BigDecimal("22.3193"),
                new BigDecimal("114.1694"),
                new BigDecimal("-33.8688"),
                new BigDecimal("-151.2093"),
                distance);
    }
}
