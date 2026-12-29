package com.example.orders.maps;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import com.example.orders.service.OrderException;
import com.example.orders.service.OrderException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;

/** Asks the Google Routes API for the driving distance between two points. */
@Component
public class GoogleMapsClient {

	private static final Logger log = LoggerFactory.getLogger(GoogleMapsClient.class);

	private final RestClient http;

	private final String apiKey;

	public GoogleMapsClient(@Value("${google.maps.base-url}") String baseUrl,
			@Value("${google.maps.api-key}") String apiKey,
			@Value("${google.maps.read-timeout}") Duration readTimeout) {
		var requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
		requestFactory.setReadTimeout(readTimeout);
		this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
		this.apiKey = apiKey.strip();
		if (this.apiKey.isEmpty()) {
			log.warn("GOOGLE_MAPS_API_KEY is not set, so orders cannot be placed");
		}
	}

	public int distanceInMeters(Coordinates origin, Coordinates destination) {
		if (apiKey.isEmpty()) {
			throw unavailable("no API key");
		}
		try {
			return readDistance(requestRoute(origin, destination));
		}
		catch (RestClientResponseException ex) {
			throw unavailable("HTTP " + ex.getStatusCode().value());
		}
		catch (RestClientException | IllegalArgumentException ex) {
			throw unavailable(ex.getClass().getSimpleName());
		}
	}

	private JsonNode requestRoute(Coordinates origin, Coordinates destination) {
		return http.post()
			.uri("/directions/v2:computeRoutes")
			.header("X-Goog-Api-Key", apiKey)
			.header("X-Goog-FieldMask", "routes.distanceMeters")
			.body(Map.of(
					"origin", waypoint(origin),
					"destination", waypoint(destination),
					"travelMode", "DRIVE",
					"routingPreference", "TRAFFIC_UNAWARE"))
			.retrieve()
			.body(JsonNode.class);
	}

	private static Map<String, Object> waypoint(Coordinates point) {
		return Map.of("location", Map.of("latLng",
				Map.of("latitude", point.latitude(), "longitude", point.longitude())));
	}

	private static int readDistance(JsonNode response) {
		if (response == null || !response.isObject()) {
			throw unavailable("unusable answer");
		}
		JsonNode routes = response.path("routes");
		if (routes.isMissingNode() || routes.isArray() && routes.isEmpty()) {
			throw new OrderException(Reason.NO_ROUTE, "No driving route between origin and destination");
		}
		JsonNode route = routes.path(0);
		if (route.isObject() && !route.has("distanceMeters")) {
			return 0; // Google leaves the field out when the distance is zero
		}
		JsonNode distance = route.path("distanceMeters");
		if (!distance.isInt() || distance.intValue() < 0) {
			throw unavailable("unusable answer");
		}
		return distance.intValue();
	}

	/** Logs our own words only: error messages from Google or the HTTP client could contain the key. */
	private static OrderException unavailable(String cause) {
		log.warn("Google distance unavailable: {}", cause);
		return new OrderException(Reason.DISTANCE_UNAVAILABLE, "Distance service is unavailable, please try again later");
	}

}
