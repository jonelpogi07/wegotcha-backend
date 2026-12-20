package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.dto.PolishGigRequest;
import com.wegotcha.backend.dto.PolishGigResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.POST;

class AiPolishServiceTest {
    private static final String API_URL = "https://ai.example.test/v1/chat/completions";
    private static final PolishGigRequest REQUEST = new PolishGigRequest(
        "A painter to paint my house.",
        "Paint in Culubasa, Bamban on December 5, 2026. Budget ₱3,000."
    );

    @Test
    void returnsOriginalTextWhenAiIsNotConfigured() {
        AiPolishService service = new AiPolishService(
            RestClient.builder().build(),
            new ObjectMapper(),
            "",
            "",
            "test-model"
        );

        assertEquals(new PolishGigResponse(REQUEST.title(), REQUEST.details()), service.polishGig(REQUEST));
    }

    @Test
    void returnsCorrectedTextWhenProtectedFactsAreUnchanged() {
        String content = "{\"title\":\"Hire a painter\",\"details\":\"Please paint my house in Culubasa, Bamban on December 5, 2026. Budget: ₱3,000.\"}";
        TestFixture fixture = serviceFor(content);

        PolishGigResponse response = fixture.service.polishGig(REQUEST);
        fixture.server.verify();

        assertEquals("Hire a painter", response.title());
        assertEquals("Please paint my house in Culubasa, Bamban on December 5, 2026. Budget: ₱3,000.", response.details());
    }

    @Test
    void fallsBackToOriginalWhenAiChangesAnAmount() {
        String content = "{\"title\":\"Hire a painter\",\"details\":\"Budget: ₱4,000. Paint in Culubasa on December 5, 2026.\"}";
        TestFixture fixture = serviceFor(content);

        assertEquals(new PolishGigResponse(REQUEST.title(), REQUEST.details()), fixture.service.polishGig(REQUEST));
        fixture.server.verify();
    }

    private TestFixture serviceFor(String content) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(API_URL))
            .andExpect(method(POST))
            .andRespond(withSuccess("""
                {"choices":[{"message":{"content":%s}}]}
                """.formatted(new ObjectMapper().valueToTree(content).toString()), MediaType.APPLICATION_JSON));
        AiPolishService service = new AiPolishService(
            builder.build(),
            new ObjectMapper(),
            API_URL,
            "test-key",
            "test-model"
        );
        return new TestFixture(service, server);
    }

    private record TestFixture(AiPolishService service, MockRestServiceServer server) {}
}
