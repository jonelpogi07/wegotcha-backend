package com.wegotcha.backend.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class EmailSenderTest {
    private static final String URL = "https://mail.example.test/send";

    @Test
    void sendsTheCodeToTheProvider() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL)).andExpect(header("api-key", "k"))
            .andExpect(jsonPath("$.sender.email").value("app@example.test"))
            .andExpect(jsonPath("$.to[0].email").value("ana@example.com"))
            .andExpect(jsonPath("$.textContent").value(org.hamcrest.Matchers.containsString("123456")))
            .andRespond(withStatus(HttpStatus.CREATED));
        new EmailSender(builder.build(), URL, "k", "app@example.test").sendCode("ana@example.com", "123456");
        server.verify();
    }

    @Test
    void aRefusalOrMissingSetupGivesAClearError() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer.bindTo(builder).build().expect(requestTo(URL)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        EmailSender refused = new EmailSender(builder.build(), URL, "k", "app@example.test");
        assertEquals(502, assertThrows(ResponseStatusException.class, () -> refused.sendCode("a@b.c", "123456")).getStatusCode().value());
        EmailSender unset = new EmailSender(RestClient.create(), URL, "", "");
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> unset.sendCode("a@b.c", "123456")).getStatusCode().value());
    }
}
