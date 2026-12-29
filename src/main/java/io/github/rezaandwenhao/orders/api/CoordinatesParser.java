package io.github.rezaandwenhao.orders.api;

import io.github.rezaandwenhao.orders.maps.Coordinates;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Checks a pair such as ["22.3193", "114.1694"] and turns it into coordinates. */
final class CoordinatesParser {

    private static final int MAX_LATITUDE = 90;

    private static final int MAX_LONGITUDE = 180;

    private static final String DECIMAL_DEGREES = "-?\\d{1,3}(\\.\\d{1,30})?";

    private CoordinatesParser() {}

    static Coordinates parse(String name, List<String> pair) {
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

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
