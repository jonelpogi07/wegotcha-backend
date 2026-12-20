package com.wegotcha.backend.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Sends native push messages through the Expo Push API. Never throws. */
@Slf4j
@Service
public class ExpoPushClient {
    static final String SEND_URL = "https://exp.host/--/api/v2/push/send";

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExpoMessage(String to, String title, String body, String channelId,
                              Map<String, String> data, Integer badge, String priority,
                              String categoryId) {}

    private final ObjectMapper mapper;
    private final String accessToken;

    public ExpoPushClient(ObjectMapper mapper,
                          @Value("${push.expo.access-token:}") String accessToken) {
        this.mapper = mapper;
        this.accessToken = accessToken;
    }

    /** Returns one entry per message: "ok", "DeviceNotRegistered", or "error". */
    public List<String> send(List<ExpoMessage> messages) {
        List<String> results = new ArrayList<>();
        if (messages == null || messages.isEmpty()) return results;
        for (int i = 0; i < messages.size(); i += 100) {
            List<ExpoMessage> batch = messages.subList(i, Math.min(i + 100, messages.size()));
            results.addAll(sendBatch(batch));
        }
        return results;
    }

    private List<String> sendBatch(List<ExpoMessage> batch) {
        List<String> out = new ArrayList<>();
        try {
            String body = post(mapper.writeValueAsString(batch));
            JsonNode data = mapper.readTree(body).path("data");
            if (data.isArray() && data.size() == batch.size()) {
                for (JsonNode ticket : data) {
                    if ("ok".equals(ticket.path("status").asText())) {
                        out.add("ok");
                    } else if ("DeviceNotRegistered".equals(ticket.path("details").path("error").asText())) {
                        out.add("DeviceNotRegistered");
                    } else {
                        out.add("error");
                    }
                }
            } else if (batch.size() > 1 && body.contains("PUSH_TOO_MANY_EXPERIENCE_IDS")) {
                // Tokens from different Expo projects (old and new app) can't share a request: send them one by one.
                for (ExpoMessage m : batch) out.addAll(sendBatch(List.of(m)));
            } else {
                log.warn("Unexpected Expo push response: {}", body);
                for (int i = 0; i < batch.size(); i++) out.add("error");
            }
        } catch (Exception e) {
            log.warn("Expo push failed: {}", e.toString());
            for (int i = 0; i < batch.size(); i++) out.add("error");
        }
        return out;
    }

    /** Performs the HTTP POST and returns the response body. Package-private seam for tests. */
    String post(String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(SEND_URL))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (accessToken != null && !accessToken.isBlank()) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString()).body();
    }

    private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).build();
}
