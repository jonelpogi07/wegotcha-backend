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
    void sendsANotice() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(URL)).andExpect(jsonPath("$.subject").value("Hello")).andExpect(jsonPath("$.textContent").value("Text"))
            .andRespond(withStatus(HttpStatus.CREATED));
        new EmailSender(builder.build(), URL, "k", "app@example.test").sendNotice("ana@example.com", "Hello", "Text");
        server.verify();
    }

    @Test
    void aRefusalOrMissingSetupGivesAClearError() {
        assertEquals(502, statusWhenProviderSays(HttpStatus.BAD_REQUEST)); // the address
        assertEquals(503, statusWhenProviderSays(HttpStatus.UNAUTHORIZED)); // our key
        assertEquals(503, statusWhenProviderSays(HttpStatus.INTERNAL_SERVER_ERROR));
        EmailSender unset = new EmailSender(RestClient.create(), URL, "", "");
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> unset.sendCode("a@b.c", "123456")).getStatusCode().value());
    }

    private static int statusWhenProviderSays(HttpStatus status) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer.bindTo(builder).build().expect(requestTo(URL)).andRespond(withStatus(status));
        EmailSender sender = new EmailSender(builder.build(), URL, "k", "app@example.test");
        return assertThrows(ResponseStatusException.class, () -> sender.sendCode("a@b.c", "123456")).getStatusCode().value();
    }

    /** Uses the real web client: the default one drops the body of a 401, which hid why Brevo refused. */
    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void logsTheProvidersReasonForA401(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            byte[] body = "{\"message\":\"Key not found\"}".getBytes();
            x.getRequestBody().readAllBytes();
            x.sendResponseHeaders(401, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        server.start();
        try {
            EmailSender sender = new EmailSender(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort() + "/", "k", "app@example.test");
            assertThrows(ResponseStatusException.class, () -> sender.sendCode("a@b.c", "123456"));
        } finally {
            server.stop(0);
        }
        org.junit.jupiter.api.Assertions.assertTrue(output.getAll().contains("Key not found"), output.getAll());
    }
}
