package io.github.rezaandwenhao.orders.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.rezaandwenhao.orders.data.Order;
import io.github.rezaandwenhao.orders.data.OrderRepository;
import io.github.rezaandwenhao.orders.maps.Coordinates;
import io.github.rezaandwenhao.orders.maps.GoogleMapsClient;
import io.github.rezaandwenhao.orders.service.OrderException.Reason;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderServiceTest {

    private static final Coordinates ORIGIN =
            new Coordinates(new BigDecimal("1"), new BigDecimal("2"));

    private static final Coordinates DESTINATION =
            new Coordinates(new BigDecimal("3"), new BigDecimal("4"));

    private final GoogleMapsClient maps = mock();

    private final OrderRepository orders = mock();

    private final OrderService service = new OrderService(maps, orders);

    @Test
    void placesAnOrderWithTheDistanceFromGoogle() {
        var saved = new Order(1, 7134, "UNASSIGNED");
        when(maps.distanceInMeters(ORIGIN, DESTINATION)).thenReturn(7134);
        when(orders.insert(
                        ORIGIN.latitude(),
                        ORIGIN.longitude(),
                        DESTINATION.latitude(),
                        DESTINATION.longitude(),
                        7134))
                .thenReturn(saved);

        assertThat(service.place(ORIGIN, DESTINATION)).isEqualTo(saved);
    }

    @Test
    void savesNothingWhenThereIsNoDistance() {
        when(maps.distanceInMeters(any(), any()))
                .thenThrow(new OrderException(Reason.NO_ROUTE, "No route"));

        assertThat(failureReason(() -> service.place(ORIGIN, DESTINATION)))
                .isEqualTo(Reason.NO_ROUTE);
        verifyNoInteractions(orders);
    }

    @Test
    void takesAFreeOrder() {
        when(orders.take(1)).thenReturn(true);

        assertThatCode(() -> service.take(1)).doesNotThrowAnyException();
    }

    @Test
    void tellsATakenOrderFromAMissingOne() {
        when(orders.exists(1)).thenReturn(true);

        assertThat(failureReason(() -> service.take(1))).isEqualTo(Reason.ALREADY_TAKEN);
        assertThat(failureReason(() -> service.take(2))).isEqualTo(Reason.NOT_FOUND);
    }

    @Test
    void turnsPageAndLimitIntoAnOffset() {
        var order = new Order(1, 7134, "UNASSIGNED");
        when(orders.list(0, 10)).thenReturn(List.of(order));
        when(orders.list(2_147_483_646_000L, 1000)).thenReturn(List.of(order, order));

        assertThat(service.list(1, 10)).hasSize(1);
        assertThat(service.list(Integer.MAX_VALUE, 1000)).hasSize(2);
    }

    private static Reason failureReason(Runnable call) {
        return catchThrowableOfType(OrderException.class, call::run).reason();
    }
}
