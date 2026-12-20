package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.GeoUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/** Road distance via public OSRM; any failure falls back to haversine x 1.5, flagged estimated. */
@Service
public class RoadDistanceService {
    public record RoadDistance(double km, boolean estimated) {}

    /** OSRM servers tried in order (comma-separated), e.g. our own instance first, then the public demo server. */
    @Value("${osrm.urls:https://router.project-osrm.org,https://routing.openstreetmap.de/routed-car}")
    String osrmUrls = "https://router.project-osrm.org,https://routing.openstreetmap.de/routed-car"; // FOSSGIS mirror: the demo server often refuses Render
    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private final ObjectMapper mapper;
    private final HttpClient http;

    @Autowired
    public RoadDistanceService(ObjectMapper mapper) {
        this(mapper, HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
    }

    RoadDistanceService(ObjectMapper mapper, HttpClient http) {
        this.mapper = mapper;
        this.http = http;
    }

    public RoadDistance distance(double fromLat, double fromLng, double toLat, double toLng) {
        if (fromLat == toLat && fromLng == toLng) return new RoadDistance(0.0, false);
        for (String base : osrmUrls.split(",")) {
            if (base.isBlank()) continue;
            Double km = roadKm(base.trim().replaceAll("/+$", ""), fromLat, fromLng, toLat, toLng);
            if (km != null) return new RoadDistance(km, false);
        }
        return new RoadDistance(GeoUtil.haversineKm(fromLat, fromLng, toLat, toLng) * 1.5, true);
    }

    private Double roadKm(String base, double fromLat, double fromLng, double toLat, double toLng) {
        try {
            String url = base + String.format(Locale.ROOT,
                "/route/v1/driving/%f,%f;%f,%f?overview=false",
                fromLng, fromLat, toLng, toLat);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
                .header("User-Agent", "wegotcha/1.0 (delivery fee quote)")
                .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                JsonNode root = mapper.readTree(res.body());
                JsonNode meters = root.path("routes").path(0).path("distance");
                if ("Ok".equals(root.path("code").asText()) && meters.isNumber()) {
                    return meters.asDouble() / 1000.0;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // IO, timeout, bad JSON: try the next server
        }
        return null;
    }
}
