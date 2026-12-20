package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;

class ExpoPushClientTest {

    @Test
    void mapsTicketErrors() throws Exception {
        ExpoPushClient client = spy(new ExpoPushClient(new ObjectMapper(), ""));
        doReturn("{\"data\":[{\"status\":\"ok\"},{\"status\":\"error\",\"details\":{\"error\":\"DeviceNotRegistered\"}}]}")
                .when(client).post(anyString());

        List<String> result = client.send(List.of(
                new ExpoPushClient.ExpoMessage("ExponentPushToken[a]", "t", "b", "chat", Map.of("link", "/x"), 1, "high", null),
                new ExpoPushClient.ExpoMessage("ExponentPushToken[b]", "t", "b", "chat", Map.of("link", "/x"), 1, "high", null)));

        assertEquals(List.of("ok", "DeviceNotRegistered"), result);
    }

    @Test
    void mixedProjectsAreResentOneByOne() throws Exception {
        ExpoPushClient client = spy(new ExpoPushClient(new ObjectMapper(), ""));
        doReturn("{\"errors\":[{\"code\":\"PUSH_TOO_MANY_EXPERIENCE_IDS\"}]}")
                .when(client).post(org.mockito.ArgumentMatchers.contains("},{"));
        doReturn("{\"data\":[{\"status\":\"ok\"}]}")
                .when(client).post(org.mockito.ArgumentMatchers.argThat(s -> s != null && !s.contains("},{")));

        List<String> result = client.send(List.of(
                new ExpoPushClient.ExpoMessage("ExponentPushToken[old]", "t", "b", "chat", Map.of(), 1, "high", null),
                new ExpoPushClient.ExpoMessage("ExponentPushToken[new]", "t", "b", "chat", Map.of(), 1, "high", null)));

        assertEquals(List.of("ok", "ok"), result);
    }

    @Test
    void omitsNullCategory() throws Exception {
        ObjectMapper m = new ObjectMapper();
        String withNull = m.writeValueAsString(new ExpoPushClient.ExpoMessage("t", "a", "b", "chat", Map.of(), 1, "high", null));
        String withCat = m.writeValueAsString(new ExpoPushClient.ExpoMessage("t", "a", "b", "chat", Map.of(), 1, "high", "chat"));
        assertFalse(withNull.contains("categoryId"));
        assertTrue(withCat.contains("\"categoryId\":\"chat\""));
    }
}
