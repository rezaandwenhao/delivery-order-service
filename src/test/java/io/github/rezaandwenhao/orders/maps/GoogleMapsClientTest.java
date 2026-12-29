package io.github.rezaandwenhao.orders.maps;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.github.rezaandwenhao.orders.service.OrderException;
import io.github.rezaandwenhao.orders.service.OrderException.Reason;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs against a fake Google on localhost. The distance, zero and no-route answers copy the real
 * API.
 */
@ExtendWith(OutputCaptureExtension.class)
class GoogleMapsClientTest {

    private static final String KEY = "secret-test-key";

    private static final Coordinates ORIGIN =
            new Coordinates(new BigDecimal("22.3193"), new BigDecimal("114.1694"));

    private static final Coordinates DESTINATION =
            new Coordinates(new BigDecimal("22.2783"), new BigDecimal("114.1747"));

    private final CountDownLatch testFinished = new CountDownLatch(1);

    private final AtomicInteger requests = new AtomicInteger();

    private HttpServer google;

    private volatile HttpHandler answer;

    private volatile HttpExchange received;

    private volatile String receivedBody;

    @BeforeEach
    void startFakeGoogle() throws IOException {
        google = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        google.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        google.createContext(
                "/",
                exchange -> {
                    requests.incrementAndGet();
                    receivedBody =
                            new String(
                                    exchange.getRequestBody().readAllBytes(),
                                    StandardCharsets.UTF_8);
                    received = exchange;
                    answer.handle(exchange);
                });
        google.start();
    }

    @AfterEach
    void stopFakeGoogle() {
        testFinished.countDown();
        google.stop(0);
    }

    @Test
    void returnsTheDistance() {
        googleAnswers(
                200,
                """
                {"routes":[{"distanceMeters":7134}]}\
                """);

        assertThat(client(KEY).distanceInMeters(ORIGIN, DESTINATION)).isEqualTo(7134);
    }

    @Test
    void sendsTheRequestGoogleExpects() {
        googleAnswers(
                200,
                """
                {"routes":[{"distanceMeters":7134}]}\
                """);

        client(KEY).distanceInMeters(ORIGIN, DESTINATION);

        assertThat(received.getRequestMethod()).isEqualTo("POST");
        assertThat(received.getRequestURI()).hasToString("/directions/v2:computeRoutes");
        assertThat(received.getRequestHeaders().getFirst("X-Goog-Api-Key")).isEqualTo(KEY);
        assertThat(received.getRequestHeaders().getFirst("X-Goog-FieldMask"))
                .isEqualTo("routes.distanceMeters");
        assertThat(received.getRequestHeaders().getFirst("Content-Type"))
                .startsWith("application/json");
        var json = JsonMapper.builder().build();
        assertThat(json.readTree(receivedBody))
                .isEqualTo(
                        json.readTree(
                                """
                                {
                                  "origin": {"location": {"latLng": {"latitude": 22.3193, "longitude": 114.1694}}},
                                  "destination": {"location": {"latLng": {"latitude": 22.2783, "longitude": 114.1747}}},
                                  "travelMode": "DRIVE",
                                  "routingPreference": "TRAFFIC_UNAWARE"
                                }\
                                """));
    }

    @Test
    void treatsARouteWithoutADistanceAsZeroMeters() {
        googleAnswers(
                200,
                """
                {"routes":[{}]}\
                """);

        assertThat(client(KEY).distanceInMeters(ORIGIN, ORIGIN)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"routes\":[]}"})
    void reportsWhenThereIsNoRoute(String body) {
        googleAnswers(200, body);

        assertThat(failureReason(client(KEY))).isEqualTo(Reason.NO_ROUTE);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 429, 500, 503})
    void isUnavailableWhenGoogleReturnsAnError(int status, CapturedOutput output) {
        googleAnswers(
                status,
                """
                {"error":{"message":"API key not valid: %s"}}\
                """
                        .formatted(KEY));

        assertThat(failureReason(client(KEY))).isEqualTo(Reason.DISTANCE_UNAVAILABLE);
        assertThat(output).contains("HTTP " + status).doesNotContain("API key not valid", KEY);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "not json",
                "[]",
                "{\"routes\":null}",
                "{\"routes\":\"bad\"}",
                "{\"routes\":{}}",
                "{\"routes\":[null]}",
                "{\"routes\":[{\"distanceMeters\":null}]}",
                "{\"routes\":[{\"distanceMeters\":\"far\"}]}",
                "{\"routes\":[{\"distanceMeters\":\"7134\"}]}",
                "{\"routes\":[{\"distanceMeters\":-1}]}",
                "{\"routes\":[{\"distanceMeters\":1.5}]}",
                "{\"routes\":[{\"distanceMeters\":2147483648}]}"
            })
    void isUnavailableWhenTheAnswerIsUnusable(String body) {
        googleAnswers(200, body);

        assertThat(failureReason(client(KEY))).isEqualTo(Reason.DISTANCE_UNAVAILABLE);
    }

    @Test
    void givesUpWhenGoogleDoesNotAnswer() {
        answer = exchange -> waitUntilTestFinished();

        assertGivesUpInTime();
    }

    @Test
    void givesUpWhenTheAnswerStopsHalfway() {
        answer =
                exchange -> {
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, 100);
                    exchange.getResponseBody()
                            .write("{\"routes\":".getBytes(StandardCharsets.UTF_8));
                    exchange.getResponseBody().flush();
                    waitUntilTestFinished();
                };

        assertGivesUpInTime();
        assertThat(received.getResponseCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void doesNotCallGoogleWithoutAKey(String key, CapturedOutput output) {
        assertThat(failureReason(client(key))).isEqualTo(Reason.DISTANCE_UNAVAILABLE);
        assertThat(output).contains("no API key");
        assertThat(requests).hasValue(0);
    }

    @Test
    void doesNotRevealAKeyThatCannotBeSent(CapturedOutput output) {
        assertThat(failureReason(client("secret\nkey"))).isEqualTo(Reason.DISTANCE_UNAVAILABLE);
        assertThat(output).contains("Google distance unavailable").doesNotContain("secret");
        assertThat(requests).hasValue(0);
    }

    private GoogleMapsClient client(String key) {
        return new GoogleMapsClient(
                "http://localhost:" + google.getAddress().getPort(), key, Duration.ofMillis(500));
    }

    private void googleAnswers(int status, String body) {
        answer =
                exchange -> {
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                };
    }

    private void waitUntilTestFinished() {
        try {
            testFinished.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void assertGivesUpInTime() {
        assertThat(
                        assertTimeoutPreemptively(
                                Duration.ofSeconds(5), () -> failureReason(client(KEY))))
                .isEqualTo(Reason.DISTANCE_UNAVAILABLE);
    }

    private static Reason failureReason(GoogleMapsClient client) {
        return catchThrowableOfType(
                        OrderException.class, () -> client.distanceInMeters(ORIGIN, DESTINATION))
                .reason();
    }
}
