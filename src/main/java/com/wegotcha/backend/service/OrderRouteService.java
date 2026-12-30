package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.OrderRouteDTO;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/** Road-following route legs for a live delivery order, from public OSRM, cached; straight lines when OSRM fails. */
@Service
public class OrderRouteService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(OrderRouteService.class);
    /** OSRM servers tried in order (comma-separated), e.g. our own instance first, then the public demo server. */
    @Value("${osrm.urls:https://router.project-osrm.org,https://routing.openstreetmap.de/routed-car}")
    String osrmUrls = "https://router.project-osrm.org,https://routing.openstreetmap.de/routed-car"; // FOSSGIS mirror: the demo server often refuses Render
    private static final Duration TIMEOUT = Duration.ofSeconds(5); // the free OSRM server is sometimes slow to connect from Render
    private static final long TTL_MS = 60 * 60_000L;
    private static final long RETRY_MS = 10_000L; // after a failed lookup, try OSRM again on a later poll
    private static final double MOVE_METERS = 150;
    private static final int MAX_ENTRIES = 2000;

    /** A road route from OSRM. We never draw a straight line: a leg OSRM could not route is left out. */
    private record Leg(List<double[]> line, Double durationSec) {}
    /** leg is null while a failed lookup waits for its retry. */
    private record Cached(double fromLat, double fromLng, double toLat, double toLng, Leg leg, long expiresAt) {}

    private final MerchantOrderRepository orderRepo;
    private final CurrentUser currentUser;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final BusinessStaffService staff;
    private final ConcurrentHashMap<String, Cached> cache = new ConcurrentHashMap<>();

    @Autowired
    public OrderRouteService(MerchantOrderRepository orderRepo, CurrentUser currentUser, ObjectMapper mapper, BusinessStaffService staff) {
        this(orderRepo, currentUser, mapper, HttpClient.newBuilder().connectTimeout(TIMEOUT).build(), staff);
    }

    OrderRouteService(MerchantOrderRepository orderRepo, CurrentUser currentUser, ObjectMapper mapper, HttpClient http, BusinessStaffService staff) {
        this.staff = staff;
        this.orderRepo = orderRepo;
        this.currentUser = currentUser;
        this.mapper = mapper;
        this.http = http;
    }

    @Transactional(readOnly = true)
    public OrderRouteDTO route(Long id) {
        User viewer = currentUser.get();
        MerchantOrder o = orderRepo.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        PartnerRider rider = o.getRider();
        boolean allowed = viewer.getRole() == Role.ADMIN
                || o.getClient().getId().equals(viewer.getId())
                || o.getMerchant().getOwner().getId().equals(viewer.getId())
                || staff.works(BusinessKind.MERCHANT, o.getMerchant().getId(), viewer)
                || (rider != null && rider.getUser().getId().equals(viewer.getId()));
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your order");

        Merchant m = o.getMerchant();
        boolean live = rider != null && MerchantOrderService.ACTIVE_WITH_RIDER.contains(o.getStatus());
        if (!live || m.getLat() == null || m.getLng() == null || o.getDropoffLat() == null || o.getDropoffLng() == null) {
            return OrderRouteDTO.none();
        }
        boolean back = o.getReturnStartedAt() != null; // nobody was there, so the last leg goes to the store
        double dLat = back ? m.getLat() : o.getDropoffLat(), dLng = back ? m.getLng() : o.getDropoffLng();
        boolean located = rider.getLastLat() != null && rider.getLastLng() != null;
        boolean pickedUp = o.getStatus() == MerchantOrderStatus.PICKED_UP;

        Leg toStore = null;
        Leg toDropoff;
        if (!located) {
            toDropoff = leg(id + ":store-drop", m.getLat(), m.getLng(), dLat, dLng, false);
        } else if (pickedUp) {
            toDropoff = leg(id + (back ? ":rider-back:" : ":rider-drop:") + rider.getId(), rider.getLastLat(), rider.getLastLng(), dLat, dLng, true);
        } else {
            toStore = leg(id + ":rider-store:" + rider.getId(), rider.getLastLat(), rider.getLastLng(), m.getLat(), m.getLng(), true);
            toDropoff = leg(id + ":store-drop", m.getLat(), m.getLng(), dLat, dLng, false);
        }
        // estimated: a leg could not be routed yet and is missing from the map, so there is no ETA.
        boolean estimated = toDropoff == null || (located && !pickedUp && toStore == null);
        Integer eta = null;
        if (located && !estimated) {
            double sec = toDropoff.durationSec() + (toStore == null ? 0 : toStore.durationSec());
            eta = (int) Math.ceil(sec / 60.0);
        }
        return new OrderRouteDTO(toStore == null ? null : toStore.line(), toDropoff == null ? null : toDropoff.line(), estimated, eta);
    }

    /**
     * A fixed leg (movesStart=false) is reused as-is; a rider leg is reused while its start stays within 150 m.
     * When OSRM fails, the last road route for this leg is kept (a slightly old start beats a straight line); with none, null.
     */
    private Leg leg(String key, double fromLat, double fromLng, double toLat, double toLng, boolean movesStart) {
        long now = System.currentTimeMillis();
        Cached c = cache.get(key);
        if (c != null && c.expiresAt() > now && c.toLat() == toLat && c.toLng() == toLng
                && GeoUtil.haversineKm(c.fromLat(), c.fromLng(), fromLat, fromLng) * 1000 <= (movesStart ? MOVE_METERS : 0.5)) {
            return c.leg();
        }
        Leg leg = fetch(fromLat, fromLng, toLat, toLng);
        if (cache.size() >= MAX_ENTRIES) cache.values().removeIf(e -> e.expiresAt() <= now);
        if (leg != null) {
            cache.put(key, new Cached(fromLat, fromLng, toLat, toLng, leg, now + TTL_MS));
            return leg;
        }
        Leg previous = c != null && c.leg() != null && c.toLat() == toLat && c.toLng() == toLng ? c.leg() : null;
        if (previous != null) {
            cache.put(key, new Cached(c.fromLat(), c.fromLng(), toLat, toLng, previous, now + RETRY_MS));
            return previous;
        }
        cache.put(key, new Cached(fromLat, fromLng, toLat, toLng, null, now + RETRY_MS));
        return null;
    }

    private Leg fetch(double fromLat, double fromLng, double toLat, double toLng) {
        for (String base : osrmUrls.split(",")) {
            if (base.isBlank()) continue;
            Leg leg = fetch(base.trim().replaceAll("/+$", ""), fromLat, fromLng, toLat, toLng);
            if (leg != null) return leg;
        }
        return null;
    }

    private Leg fetch(String base, double fromLat, double fromLng, double toLat, double toLng) {
        try {
            String url = base + String.format(Locale.ROOT,
                "/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson",
                fromLng, fromLat, toLng, toLat);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT)
                .header("User-Agent", "wegotcha/1.0 (delivery route)").GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) {
                JsonNode root = mapper.readTree(res.body());
                JsonNode r = root.path("routes").path(0);
                JsonNode coords = r.path("geometry").path("coordinates");
                if ("Ok".equals(root.path("code").asText()) && r.path("duration").isNumber() && coords.isArray() && coords.size() >= 2) {
                    List<double[]> line = new ArrayList<>(coords.size());
                    for (JsonNode p : coords) line.add(new double[]{p.get(1).asDouble(), p.get(0).asDouble()});
                    return new Leg(line, r.path("duration").asDouble());
                }
            }
            log.warn("OSRM route failed at {}: HTTP {} {}", base, res.statusCode(), res.body().length() > 200 ? res.body().substring(0, 200) : res.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("OSRM route failed at {}: {}", base, e.toString()); // IO, timeout, bad JSON
        }
        return null;
    }
}
