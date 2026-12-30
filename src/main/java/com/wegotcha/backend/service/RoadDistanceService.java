package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.wegotcha.backend.common.GeoUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/** Road distance via public OSRM; any failure falls back to haversine x 1.5, flagged estimated. */
@Service
public class RoadDistanceService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RoadDistanceService.class);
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

    private static final long KEEP_MS = 60 * 60_000L;
    private static final long RETRY_MS = 30_000L; // riders ask every few seconds; do not wait on a dead road server each time
    private static final int MAX_PLACES = 90; // the public servers take up to 100 places in one request
    private static final int MAX_KEPT = 5000;

    private record Kept(double km, long until) {}
    private final ConcurrentHashMap<String, Kept> kept = new ConcurrentHashMap<>();
    private volatile long tableRetryAt;

    /**
     * Road km from one place to each of the others, in one request. Kept for an hour while the start stays within about 100 m.
     * What cannot be measured now gets the same estimate as {@link #distance} and is asked again later.
     */
    public List<Double> kmToEach(double fromLat, double fromLng, List<double[]> places) {
        long now = System.currentTimeMillis();
        List<double[]> missing = places.stream().filter(p -> !samePlace(fromLat, fromLng, p) && !fresh(key(fromLat, fromLng, p), now))
            .limit(MAX_PLACES).toList();
        if (!missing.isEmpty() && now >= tableRetryAt) {
            List<Double> km = roadKmToEach(fromLat, fromLng, missing);
            if (km == null) {
                tableRetryAt = System.currentTimeMillis() + RETRY_MS;
                log.warn("No road server answered; riders see estimated km for {} stores", missing.size());
            } else {
                if (kept.size() > MAX_KEPT) kept.clear();
                for (int i = 0; i < missing.size(); i++) {
                    if (km.get(i) != null) kept.put(key(fromLat, fromLng, missing.get(i)), new Kept(km.get(i), now + KEEP_MS));
                }
            }
        }
        List<Double> out = new ArrayList<>();
        for (double[] p : places) {
            Kept k = kept.get(key(fromLat, fromLng, p));
            out.add(samePlace(fromLat, fromLng, p) ? 0.0 : k != null ? k.km() : GeoUtil.haversineKm(fromLat, fromLng, p[0], p[1]) * 1.5);
        }
        return out;
    }

    private static boolean samePlace(double lat, double lng, double[] p) { return lat == p[0] && lng == p[1]; }

    private boolean fresh(String key, long now) {
        Kept k = kept.get(key);
        return k != null && k.until() > now;
    }

    private static String key(double fromLat, double fromLng, double[] to) {
        return String.format(Locale.ROOT, "%.3f,%.3f>%f,%f", fromLat, fromLng, to[0], to[1]);
    }

    /** Null when no server answered; a null inside means no road to that place. */
    private List<Double> roadKmToEach(double fromLat, double fromLng, List<double[]> places) {
        String coords = String.format(Locale.ROOT, "%f,%f;", fromLng, fromLat)
            + places.stream().map(p -> String.format(Locale.ROOT, "%f,%f", p[1], p[0])).collect(Collectors.joining(";"));
        for (String base : osrmUrls.split(",")) {
            if (base.isBlank()) continue;
            JsonNode row = ask(base.trim().replaceAll("/+$", "") + "/table/v1/driving/" + coords + "?sources=0&annotations=distance")
                .path("distances").path(0);
            if (row.size() != places.size() + 1) continue;
            List<Double> km = new ArrayList<>();
            for (int i = 1; i < row.size(); i++) km.add(row.get(i).isNumber() ? (Double) (row.get(i).asDouble() / 1000.0) : null);
            return km;
        }
        return null;
    }

    private Double roadKm(String base, double fromLat, double fromLng, double toLat, double toLng) {
        JsonNode meters = ask(base + String.format(Locale.ROOT, "/route/v1/driving/%f,%f;%f,%f?overview=false",
            fromLng, fromLat, toLng, toLat)).path("routes").path(0).path("distance");
        return meters.isNumber() ? (Double) (meters.asDouble() / 1000.0) : null;
    }

    /** The server's answer, or a missing node when it did not give a good one. */
    private JsonNode ask(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
                .header("User-Agent", "wegotcha/1.0 (delivery fee quote)")
                .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                JsonNode root = mapper.readTree(res.body());
                if ("Ok".equals(root.path("code").asText())) return root;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // IO, timeout, bad JSON: try the next server
        }
        return MissingNode.getInstance();
    }
}
