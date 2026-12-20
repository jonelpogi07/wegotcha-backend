package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.GeoUtil;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RoadDistanceServiceTest {
    private final HttpClient http = mock(HttpClient.class);
    private final RoadDistanceService service = new RoadDistanceService(new ObjectMapper(), http);

    @SuppressWarnings("unchecked")
    private void respond(int status, String body) throws Exception {
        HttpResponse<String> res = mock(HttpResponse.class);
        when(res.statusCode()).thenReturn(status);
        when(res.body()).thenReturn(body);
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(res);
    }

    @Test
    void okRouteUsesOsrmMeters() throws Exception {
        respond(200, "{\"code\":\"Ok\",\"routes\":[{\"distance\":3040}]}");
        var d = service.distance(10.0, 120.0, 10.02, 120.02);
        assertEquals(3.04, d.km(), 1e-9);
        assertFalse(d.estimated());
    }

    @Test
    @SuppressWarnings("unchecked")
    void ownServerDownFallsBackToTheNextServer() throws Exception {
        service.osrmUrls = "https://osrm.example.test/, https://router.project-osrm.org";
        HttpResponse<String> res = mock(HttpResponse.class);
        when(res.statusCode()).thenReturn(200);
        when(res.body()).thenReturn("{\"code\":\"Ok\",\"routes\":[{\"distance\":1500}]}");
        when(http.send(any(), any(HttpResponse.BodyHandler.class)))
            .thenThrow(new HttpTimeoutException("asleep"))
            .thenReturn(res);
        var d = service.distance(10.0, 120.0, 10.02, 120.02);
        assertEquals(1.5, d.km(), 1e-9);
        assertFalse(d.estimated());
        var urls = org.mockito.ArgumentCaptor.forClass(java.net.http.HttpRequest.class);
        verify(http, times(2)).send(urls.capture(), any(HttpResponse.BodyHandler.class));
        assertTrue(urls.getAllValues().get(0).uri().toString().startsWith("https://osrm.example.test/route/v1/driving/"));
        assertTrue(urls.getAllValues().get(1).uri().toString().startsWith("https://router.project-osrm.org/route/v1/driving/"));
    }

    @Test
    void noRouteFallsBackToHaversineTimes1_3() throws Exception {
        respond(200, "{\"code\":\"NoRoute\"}");
        assertFallback();
    }

    @Test
    void ioErrorFallsBack() throws Exception {
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new IOException("down"));
        assertFallback();
    }

    @Test
    void timeoutFallsBack() throws Exception {
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenThrow(new HttpTimeoutException("slow"));
        assertFallback();
    }

    @Test
    void garbageBodyFallsBack() throws Exception {
        respond(200, "<html>");
        assertFallback();
    }

    @Test
    void samePinIsZeroWithoutCallingOsrm() throws Exception {
        var d = service.distance(10.0, 120.0, 10.0, 120.0);
        assertEquals(0.0, d.km());
        assertFalse(d.estimated());
        verifyNoInteractions(http);
    }

    private void assertFallback() {
        var d = service.distance(10.0, 120.0, 10.02, 120.02);
        assertEquals(GeoUtil.haversineKm(10.0, 120.0, 10.02, 120.02) * 1.5, d.km(), 1e-9);
        assertTrue(d.estimated());
    }
}
