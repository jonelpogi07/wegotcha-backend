package com.wegotcha.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Sends email through Brevo's web API, because Render's free plan blocks normal email ports. */
@Service
public class EmailSender {
    private static final Logger log = LoggerFactory.getLogger(EmailSender.class);

    private final RestClient restClient;
    private final String url;
    private final String apiKey;
    private final String from;

    @Autowired
    public EmailSender(RestClient.Builder builder, @Value("${app.email.url}") String url,
                       @Value("${app.email.api-key:}") String apiKey, @Value("${app.email.sender:}") String from) {
        this(withTimeouts(builder), url, apiKey, from);
    }

    EmailSender(RestClient restClient, String url, String apiKey, String from) {
        this.restClient = restClient;
        this.url = url;
        this.apiKey = apiKey.trim();
        this.from = from.trim();
    }

    private static RestClient withTimeouts(RestClient.Builder builder) {
        // Not SimpleClientHttpRequestFactory: it drops the body of a 401, which holds the provider's reason.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(10));
        return builder.requestFactory(factory).build();
    }

    public void sendCode(String to, String code) {
        send(to, "Your wegotcha code", "Your wegotcha code is " + code + ".\n\nIt works for " + EmailCodeService.VALID_MINUTES
            + " minutes. Never share it with anyone. If you did not ask for it, ignore this email.");
    }

    /** In the background: a slow or failed email must not stop what the person was doing. */
    @org.springframework.scheduling.annotation.Async
    public void sendNotice(String to, String subject, String text) {
        send(to, subject, text);
    }

    private void send(String to, String subject, String text) {
        if (apiKey.isBlank() || from.isBlank()) {
            log.error("Email is not set up: BREVO_API_KEY or EMAIL_SENDER is missing");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "We cannot send emails right now. Please try again later.");
        }
        try {
            restClient.post().uri(url).header("api-key", apiKey).body(Map.of(
                "sender", Map.of("name", "wegotcha", "email", from),
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                "textContent", text
            )).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            // The provider's own reason; it never holds the code we sent.
            log.error("Email provider refused or did not answer: {}", e instanceof RestClientResponseException r
                ? r.getStatusCode() + " " + r.getResponseBodyAsString().replaceAll("[\\w.+-]+@[\\w.-]+", "[email]").replaceAll("\\s+", " ")
                : e.getClass().getSimpleName());
            throw e instanceof HttpClientErrorException.BadRequest
                ? new ResponseStatusException(HttpStatus.BAD_GATEWAY, "We could not send the email. Check the address and try again.")
                : new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "We cannot send emails right now. Please try again later.");
        }
    }
}
