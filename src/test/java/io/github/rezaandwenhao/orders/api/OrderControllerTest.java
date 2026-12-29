package io.github.rezaandwenhao.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.rezaandwenhao.orders.data.Order;
import io.github.rezaandwenhao.orders.maps.Coordinates;
import io.github.rezaandwenhao.orders.service.OrderException;
import io.github.rezaandwenhao.orders.service.OrderException.Reason;
import io.github.rezaandwenhao.orders.service.OrderService;
import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(OrderController.class)
@Import(JacksonConfig.class)
class OrderControllerTest {

    private static final String VALID_ORDER =
            """
            {"origin":["22.3193","114.1694"],"destination":["-22.2783","-114.1747"]}\
            """;

    private static final String TAKEN =
            """
            {"status":"TAKEN"}\
            """;

    @Autowired MockMvcTester mvc;

    @MockitoBean OrderService service;

    @Test
    void placesAnOrder() {
        when(service.place(point("22.3193", "114.1694"), point("-22.2783", "-114.1747")))
                .thenReturn(new Order(1, 7134, "UNASSIGNED"));

        assertSuccess(
                post(VALID_ORDER),
                """
                {"id":1,"distance":7134,"status":"UNASSIGNED"}\
                """);
    }

    @Test
    void acceptsCoordinatesAtTheirLimits() {
        when(service.place(point("90", "180"), point("-90.0", "-180.0")))
                .thenReturn(new Order(1, 0, "UNASSIGNED"));

        assertThat(
                        post(
                                """
                                {"origin":["90","180"],"destination":["-90.0","-180.0"]}\
                                """))
                .hasStatus(200);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "null",
                "\"22.3,114.1\"",
                "{}",
                "[]",
                "[\"22.3\"]",
                "[\"22.3\",\"114.1\",\"0\"]",
                "[22.3,114.1]",
                "[22,114]",
                "[22.3,\"114.1\"]",
                "[true,\"114.1\"]",
                "[null,\"114.1\"]",
                "[\"22.3\",null]",
                "[[\"22.3\"],\"114.1\"]",
                "[\"\",\"114.1\"]",
                "[\"abc\",\"114.1\"]",
                "[\"NaN\",\"114.1\"]",
                "[\"1e1\",\"114.1\"]",
                "[\" 22\",\"114.1\"]",
                "[\"+22\",\"114.1\"]",
                "[\"22.\",\"114.1\"]",
                "[\"90.000000000000000000000000000001\",\"114.1\"]",
                "[\"-90.1\",\"114.1\"]",
                "[\"114.1\",\"22.3\"]",
                "[\"22.3\",\"180.1\"]",
                "[\"22.3\",\"-180.1\"]"
            })
    void rejectsBadCoordinates(String pair) {
        String good = "[\"22.3\",\"114.1\"]";

        assertError(post("{\"origin\":%s,\"destination\":%s}".formatted(pair, good)), 400);
        assertError(post("{\"origin\":%s,\"destination\":%s}".formatted(good, pair)), 400);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "null",
                "{",
                "[]",
                "{}",
                "{\"origin\":[\"1\",\"2\"]}",
                "{\"destination\":[\"1\",\"2\"]}"
            })
    void rejectsABadOrderBody(String body) {
        assertError(post(body), 400);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '`',
            value = {
                "{\"origin\":[\"1\",\"2\"],\"destination\":[\"1\",2.5]} | destination[1] has the wrong type",
                "{\"origin\":\"1,2\"} | origin has the wrong type",
                "[] | Request body must be one JSON object",
                "{} {} | Request body must be one JSON object",
                "` ` | Request body must be one JSON object",
                "{\"origin\": | Request body cannot be read as JSON",
                "null | Request body is required",
                "`` | Request body is required"
            })
    void saysWhatIsWrongWithTheBody(String body, String message) {
        assertThat(assertError(post(body), 400)).isEqualTo(message);
    }

    @Test
    void takesAnOrder() {
        assertSuccess(
                patch("42", TAKEN),
                """
                {"status":"SUCCESS"}\
                """);
        verify(service).take(42);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "1.0", "9223372036854775808"})
    void rejectsABadId(String id) {
        assertError(patch(id, TAKEN), 400);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "null",
                "{",
                "{}",
                "{\"status\":null}",
                "{\"status\":1}",
                "{\"status\":\"taken\"}",
                "{\"status\":\"UNASSIGNED\"}"
            })
    void rejectsABadTakeBody(String body) {
        assertError(patch("1", body), 400);
        verifyNoInteractions(service);
    }

    @Test
    void saysWhatTheStatusMustBe() {
        assertThat(assertError(patch("1", "{\"status\":\"DONE\"}"), 400))
                .isEqualTo("status must be TAKEN");
        assertThat(assertError(patch("1", "{\"status\":1}"), 400))
                .isEqualTo("status has the wrong type");
    }

    @Test
    void listsOrders() {
        when(service.list(2, 1000))
                .thenReturn(List.of(new Order(1, 7134, "UNASSIGNED"), new Order(2, 0, "TAKEN")));

        assertSuccess(
                get("page=2&limit=1000"),
                """
                [{"id":1,"distance":7134,"status":"UNASSIGNED"},{"id":2,"distance":0,"status":"TAKEN"}]\
                """);
    }

    @Test
    void listsNothingAsAnEmptyArray() {
        assertSuccess(get("page=1&limit=10"), "[]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-1", "abc", "1.5", "2147483648", "99999999999999999999"})
    void rejectsABadPageOrLimit(String value) {
        assertError(get("page=" + value + "&limit=10"), 400);
        assertError(get("page=1&limit=" + value), 400);
        verifyNoInteractions(service);
    }

    @Test
    void saysWhichNumberIsOutsideItsLimits() {
        assertThat(assertError(get("page=0&limit=1001"), 400)).contains("page", "limit", "1000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=1", "limit=10", "page=1&limit=1001"})
    void rejectsAMissingParameterOrALimitThatIsTooHigh(String query) {
        assertError(get(query), 400);
        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({"NOT_FOUND,404", "ALREADY_TAKEN,409", "NO_ROUTE,422", "DISTANCE_UNAVAILABLE,503"})
    void givesEachFailureItsOwnStatus(Reason reason, int status) {
        doThrow(new OrderException(reason, "Clear message")).when(service).take(anyLong());

        assertThat(assertError(patch("1", TAKEN), status)).isEqualTo("Clear message");
    }

    @Test
    void hidesTheDetailsOfAnUnexpectedFailure() {
        when(service.list(anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("secret detail"));

        assertThat(assertError(get("page=1&limit=10"), 500)).isEqualTo("Internal server error");
    }

    @Test
    void changesNothingForACallerThatDoesNotAcceptJson() {
        var place =
                mvc.post()
                        .uri("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_ORDER);
        var take =
                mvc.patch().uri("/orders/1").contentType(MediaType.APPLICATION_JSON).content(TAKEN);

        assertError(place.accept(MediaType.TEXT_PLAIN).exchange(), 406);
        assertError(take.accept(MediaType.TEXT_PLAIN).exchange(), 406);
        verifyNoInteractions(service);
    }

    @Test
    void answersInJsonWhenSpringRejectsTheRequest() {
        assertError(mvc.get().uri("/unknown").exchange(), 404);
        assertError(mvc.put().uri("/orders").exchange(), 405);
        assertError(
                mvc.post()
                        .uri("/orders")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content(VALID_ORDER)
                        .exchange(),
                415);
    }

    private MvcTestResult post(String body) {
        return mvc.post()
                .uri("/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult patch(String encodedId, String body) {
        return mvc.patch()
                .uri(URI.create("/orders/" + encodedId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult get(String encodedQuery) {
        return mvc.get().uri(URI.create("/orders?" + encodedQuery)).exchange();
    }

    private static void assertSuccess(MvcTestResult result, String json) {
        assertThat(result).hasStatus(200).hasContentType(MediaType.APPLICATION_JSON);
        assertThat(result).bodyJson().isStrictlyEqualTo(json);
    }

    /** Checks the status and that "error" is the only key, then returns its message. */
    private static String assertError(MvcTestResult result, int status) {
        assertThat(result).hasStatus(status).hasContentType(MediaType.APPLICATION_JSON);
        JsonNode body =
                JsonMapper.builder().build().readTree(result.getResponse().getContentAsByteArray());
        assertThat(body.propertyNames()).containsExactly("error");
        assertThat(body.path("error").stringValue()).isNotBlank();
        return body.path("error").stringValue();
    }

    private static Coordinates point(String latitude, String longitude) {
        return new Coordinates(new BigDecimal(latitude), new BigDecimal(longitude));
    }
}
