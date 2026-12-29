package io.github.rezaandwenhao.orders;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The whole app over real HTTP, with real MySQL. Only Google is fake. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class OrderApiIntegrationTest {

    private static final String ORDER =
            """
            {"origin":["22.3193","114.1694"],"destination":["22.2783","114.1747"]}\
            """;

    private static final String TAKEN =
            """
            {"status":"TAKEN"}\
            """;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final HttpServer google = startFakeGoogle();

    private static volatile int googleStatus;

    private static volatile String googleBody;

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort int port;

    @Autowired JdbcClient jdbc;

    @DynamicPropertySource
    static void useFakeGoogle(DynamicPropertyRegistry settings) {
        settings.add(
                "google.maps.base-url", () -> "http://localhost:" + google.getAddress().getPort());
        settings.add("google.maps.api-key", () -> "test-key");
    }

    @AfterAll
    static void stopFakeGoogle() {
        google.stop(0);
    }

    @BeforeEach
    void startWithNoOrders() {
        jdbc.sql("DELETE FROM orders").update();
        googleAnswers(200, 7134);
    }

    @Test
    void placesListsAndTakesAnOrderOnce() throws Exception {
        String order = place(7134);
        long id = idOf(order);
        assertSuccess(send("GET", "/orders?page=1&limit=10", null), "[%s]".formatted(order));

        assertSuccess(
                send("PATCH", "/orders/" + id, TAKEN),
                """
                {"status":"SUCCESS"}\
                """);
        assertError(send("PATCH", "/orders/" + id, TAKEN), 409);
        assertSuccess(
                send("GET", "/orders?page=1&limit=10", null),
                """
                [{"id":%d,"distance":7134,"status":"TAKEN"}]\
                """
                        .formatted(id));

        assertError(send("PATCH", "/orders/" + (id + 1), TAKEN), 404);
    }

    @Test
    void listsPageByPage() throws Exception {
        String first = place(1);
        String second = place(2);
        String third = place(3);

        assertSuccess(
                send("GET", "/orders?page=1&limit=2", null), "[%s,%s]".formatted(first, second));
        assertSuccess(send("GET", "/orders?page=2&limit=2", null), "[%s]".formatted(third));
        assertSuccess(send("GET", "/orders?page=3&limit=2", null), "[]");
        assertSuccess(send("GET", "/orders?page=2147483647&limit=1000", null), "[]");
    }

    @ParameterizedTest
    @CsvSource({"500, 503", "200, 422"})
    void savesNothingWhenGoogleGivesNoDistance(int googleAnswer, int expected) throws Exception {
        googleStatus = googleAnswer;
        googleBody = "{}";

        assertError(send("POST", "/orders", ORDER), expected);
        assertSuccess(send("GET", "/orders?page=1&limit=10", null), "[]");
    }

    @Test
    @Timeout(value = 60, threadMode = ThreadMode.SEPARATE_THREAD)
    void letsExactlyOneOfManySimultaneousClientsTakeAnOrder() throws Exception {
        int clients = 20;
        long id = idOf(place(7134));
        var startTogether = new CyclicBarrier(clients);
        Callable<HttpResponse<String>> client =
                () -> {
                    startTogether.await(10, TimeUnit.SECONDS);
                    return send("PATCH", "/orders/" + id, TAKEN);
                };

        int successes = 0;
        try (var pool = Executors.newFixedThreadPool(clients)) {
            for (var result :
                    pool.invokeAll(Collections.nCopies(clients, client), 30, TimeUnit.SECONDS)) {
                if (result.get().statusCode() == 200) {
                    successes++;
                    assertSuccess(
                            result.get(),
                            """
                            {"status":"SUCCESS"}\
                            """);
                } else {
                    assertError(result.get(), 409);
                }
            }
        }

        assertThat(successes).isEqualTo(1);
        assertSuccess(
                send("GET", "/orders?page=1&limit=10", null),
                """
                [{"id":%d,"distance":7134,"status":"TAKEN"}]\
                """
                        .formatted(id));
    }

    @ParameterizedTest
    @CsvSource({
        "GET, /unknown, 404",
        "PUT, /orders, 405",
        "TRACE, /orders, 405",
        "GET, /orders?page=%ff&limit=1, 400"
    })
    void answersInJsonWhenTheRequestIsWrong(String method, String path, int status)
            throws Exception {
        assertError(send(method, path, null), status);
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /orders, application/x-www-form-urlencoded",
        "POST, /orders, multipart/form-data",
        "PATCH, /orders/1, application/x-www-form-urlencoded",
        "PATCH, /orders/1, multipart/form-data"
    })
    void answersInJsonWhenTheBodyIsABrokenForm(String method, String path, String contentType)
            throws Exception {
        var request =
                HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", contentType)
                        .method(method, BodyPublishers.ofString("a=%zz"));

        assertError(http.send(request.build(), BodyHandlers.ofString()), 415);
    }

    /**
     * Tomcat rejects these before Spring sees them. Java's HTTP client refuses to send them, so use
     * a socket.
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "GET /orders/%zz HTTP/1.1",
                "GET /orders/{id} HTTP/1.1",
                "GET /orders?page=1&limit={x} HTTP/1.1",
                "GET /orders?page=\"a\"&limit=1 HTTP/1.1",
                "PATCH /orders/1%2F2 HTTP/1.1",
                "nonsense"
            })
    void answersInJsonWhenTomcatRejectsTheRequest(String requestLine) throws Exception {
        String response = sendRaw(requestLine + "\r\nHost: localhost\r\nConnection: close\r\n\r\n");

        assertThat(response)
                .startsWith("HTTP/1.1 400")
                .contains("Content-Type: application/json")
                .endsWith("\r\n\r\n{\"error\":\"Bad Request\"}");
    }

    @Test
    void hidesTheDetailsOfADatabaseFailure() throws Exception {
        jdbc.sql("RENAME TABLE orders TO orders_away").update();
        try {
            assertThat(assertError(send("GET", "/orders?page=1&limit=10", null), 500))
                    .isEqualTo("Internal server error");
        } finally {
            jdbc.sql("RENAME TABLE orders_away TO orders").update();
        }
    }

    @Test
    void answersInJsonWhenTheHeadersAreTooLarge() throws Exception {
        var request =
                HttpRequest.newBuilder(uri("/orders?page=1&limit=10"))
                        .header("X-Large", "a".repeat(9000));

        assertError(http.send(request.build(), BodyHandlers.ofString()), 400);
    }

    private static HttpServer startFakeGoogle() {
        try {
            var server =
                    HttpServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext(
                    "/",
                    exchange -> {
                        byte[] body = googleBody.getBytes(StandardCharsets.UTF_8);
                        exchange.getResponseHeaders().add("Content-Type", "application/json");
                        exchange.sendResponseHeaders(googleStatus, body.length);
                        exchange.getResponseBody().write(body);
                        exchange.close();
                    });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void googleAnswers(int status, int distance) {
        googleStatus = status;
        googleBody = "{\"routes\":[{\"distanceMeters\":%d}]}".formatted(distance);
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        var request =
                HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(20))
                        .header("Content-Type", "application/json")
                        .method(
                                method,
                                body == null
                                        ? BodyPublishers.noBody()
                                        : BodyPublishers.ofString(body));
        return http.send(request.build(), BodyHandlers.ofString());
    }

    private String sendRaw(String request) throws IOException {
        try (var socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    /** Places an order, checks the answer and returns its JSON. */
    private String place(int distance) throws Exception {
        googleAnswers(200, distance);
        var response = send("POST", "/orders", ORDER);
        assertThat(idOf(response.body())).isPositive();
        assertSuccess(
                response,
                """
                {"id":%d,"distance":%d,"status":"UNASSIGNED"}\
                """
                        .formatted(idOf(response.body()), distance));
        return response.body();
    }

    private static long idOf(String order) {
        return JSON.readTree(order).path("id").longValue();
    }

    private static void assertSuccess(HttpResponse<String> response, String json) {
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(json(response)).isEqualTo(JSON.readTree(json));
    }

    /** Checks the status and that "error" is the only key, then returns its message. */
    private static String assertError(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow())
                .startsWith("application/json");
        assertThat(json(response).propertyNames()).containsExactly("error");
        assertThat(json(response).path("error").stringValue()).isNotBlank();
        return json(response).path("error").stringValue();
    }

    private static JsonNode json(HttpResponse<String> response) {
        return JSON.readTree(response.body());
    }
}
