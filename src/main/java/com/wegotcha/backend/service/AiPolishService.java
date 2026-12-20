package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.wegotcha.backend.dto.PolishGigRequest;
import com.wegotcha.backend.dto.PolishGigResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiPolishService {
    private static final Logger log = LoggerFactory.getLogger(AiPolishService.class);
    private static final String SYSTEM_PROMPT = """
        Correct the grammar and wording of a local gig title and its details. Make them natural, clear, and concise.
        Preserve the original meaning. Do not invent information or change, omit, or reformat prices, numbers, dates,
        times, payment methods, or any location/barangay names. Return only a JSON object with string fields "title"
        and "details".
        """;
    private static final Pattern NUMBER_PATTERN = Pattern.compile(
        "(?<![\\p{L}\\p{N}])\\d[\\d,]*(?:\\.\\d+)?(?![\\p{L}\\p{N}])"
    );
    private static final Pattern CALENDAR_WORD_PATTERN = Pattern.compile(
        "\\b(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|"
            + "Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?|today|tomorrow|tonight|"
            + "Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday)\\b",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern TIME_MARKER_PATTERN = Pattern.compile(
        "\\b(?:am|pm)\\b",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final Pattern PAYMENT_METHOD_PATTERN = Pattern.compile(
        "\\b(?:cash|gcash|maya|bank\\s+transfer)\\b",
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );
    private static final List<String> LOCATION_NAMES = List.of(
        "Virgen de los Remedios", "San Vicente", "San Rafael", "San Nicolas", "San Pedro",
        "San Roque", "Santo Niño", "Dela Cruz", "Culubasa", "Anupul", "Malonzo", "Lourdes",
        "Bangcu", "Banaba", "La Paz", "Bamban", "Tarlac"
    );
    private static final Pattern BARANGAY_PATTERN = Pattern.compile(
        LOCATION_NAMES.stream()
            .sorted(Comparator.comparingInt(String::length).reversed())
            .map(Pattern::quote)
            .reduce((left, right) -> left + "|" + right)
            .map(pattern -> "\\b(?:" + pattern + ")\\b")
            .orElse("(?!)"),
        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiUrl;
    private final String apiKey;
    private final String model;

    @Autowired
    public AiPolishService(
        RestClient.Builder restClientBuilder,
        ObjectMapper objectMapper,
        @Value("${app.ai.polish.url:}") String apiUrl,
        @Value("${app.ai.polish.api-key:}") String apiKey,
        @Value("${app.ai.polish.model:gpt-4o-mini}") String model
    ) {
        this(buildRestClient(restClientBuilder), objectMapper, apiUrl, apiKey, model);
    }

    AiPolishService(
        RestClient restClient,
        ObjectMapper objectMapper,
        String apiUrl,
        String apiKey,
        String model
    ) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.apiUrl = apiUrl;
        this.apiKey = apiKey;
        this.model = model;
    }

    private static RestClient buildRestClient(RestClient.Builder restClientBuilder) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3_000);
        requestFactory.setReadTimeout(8_000);
        return restClientBuilder.requestFactory(requestFactory).build();
    }

    public PolishGigResponse polishGig(PolishGigRequest request) {
        if (apiUrl.isBlank() || apiKey.isBlank()) {
            return original(request);
        }

        String input;
        try {
            input = objectMapper.writeValueAsString(Map.of("title", request.title(), "details", request.details()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not encode gig text for AI polishing", exception);
        }
        JsonNode response = restClient.post()
            .uri(apiUrl)
            .header("Authorization", "Bearer " + apiKey)
            .body(Map.of(
                "model", model,
                "messages", List.of(
                    Map.of("role", "system", "content", SYSTEM_PROMPT),
                    Map.of("role", "user", "content", input)
                )
            ))
            .retrieve()
            .body(JsonNode.class);

        String content = response == null
            ? null
            : response.path("choices").path(0).path("message").path("content").asText(null);
        if (content == null || content.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI polishing returned an empty response");
        }

        JsonNode polished;
        try {
            polished = objectMapper.readTree(stripCodeFence(content));
        } catch (JsonProcessingException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI polishing returned invalid text", exception);
        }

        String title = polished.path("title").asText("").trim();
        String details = polished.path("details").asText("").trim();
        if (title.isBlank() || details.isBlank() || title.length() > 500 || details.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI polishing returned invalid gig text");
        }

        if (!preservesProtectedFacts(request, title, details)) {
            log.warn("AI gig polish changed a protected price, date, or location; using the original text");
            return original(request);
        }
        return new PolishGigResponse(title, details);
    }

    private static String stripCodeFence(String content) {
        String trimmed = content.trim();
        if (!trimmed.startsWith("```")) return trimmed;
        int firstLineEnd = trimmed.indexOf('\n');
        int lastFence = trimmed.lastIndexOf("```");
        if (firstLineEnd < 0 || lastFence <= firstLineEnd) return trimmed;
        return trimmed.substring(firstLineEnd + 1, lastFence).trim();
    }

    private static boolean preservesProtectedFacts(PolishGigRequest original, String title, String details) {
        String originalText = original.title() + " " + original.details();
        String polishedText = title + " " + details;
        return extract(NUMBER_PATTERN, originalText).equals(extract(NUMBER_PATTERN, polishedText))
            && extract(CALENDAR_WORD_PATTERN, originalText).equals(extract(CALENDAR_WORD_PATTERN, polishedText))
            && extract(TIME_MARKER_PATTERN, originalText).equals(extract(TIME_MARKER_PATTERN, polishedText))
            && extract(PAYMENT_METHOD_PATTERN, originalText).equals(extract(PAYMENT_METHOD_PATTERN, polishedText))
            && extract(BARANGAY_PATTERN, originalText).equals(extract(BARANGAY_PATTERN, polishedText));
    }

    private static List<String> extract(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        List<String> values = new ArrayList<>();
        while (matcher.find()) values.add(matcher.group().toLowerCase());
        return values;
    }

    private static PolishGigResponse original(PolishGigRequest request) {
        return new PolishGigResponse(request.title(), request.details());
    }
}
