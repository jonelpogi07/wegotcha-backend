package com.wegotcha.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RateLimitFilterTest {
    private final RateLimitFilter filter = new RateLimitFilter();

    private int login(String cloudflareIp, String forwardedFor) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        if (cloudflareIp != null) req.addHeader("CF-Connecting-IP", cloudflareIp);
        if (forwardedFor != null) req.addHeader("X-Forwarded-For", forwardedFor);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void changingForwardedForDoesNotResetTheLimit() throws Exception {
        for (int i = 0; i < 20; i++) assertEquals(200, login("203.0.113.7", "10.0.0." + i));
        assertEquals(429, login("203.0.113.7", "10.0.0.99"));
    }

    @Test
    void clientsAreLimitedSeparately() throws Exception {
        for (int i = 0; i < 21; i++) login("203.0.113.7", null);
        assertEquals(200, login("203.0.113.8", null));
    }

    @Test
    void withoutCloudflareClientsStillGetTheirOwnLimit() throws Exception {
        for (int i = 0; i < 21; i++) login(null, "198.51.100.1");
        assertEquals(429, login(null, "198.51.100.1"));
        assertEquals(200, login(null, "198.51.100.2"));
    }

    @Test
    void emailCodesHaveTheirOwnSmallerLimit() throws Exception {
        for (int i = 0; i < 10; i++) assertEquals(200, emailCode());
        assertEquals(429, emailCode());
        assertEquals(200, login("203.0.113.7", null));
    }

    private int emailCode() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/auth/email-code");
        req.addHeader("CF-Connecting-IP", "203.0.113.7");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void savingAPhoneNumberIsLimitedButReadingItIsNot() throws Exception {
        for (int i = 0; i < 20; i++) assertEquals(200, phoneCheck("PUT"));
        assertEquals(429, phoneCheck("PUT"));
        assertEquals(200, phoneCheck("GET"));
    }

    private int phoneCheck(String method) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, "/api/v1/phone-check");
        req.addHeader("CF-Connecting-IP", "203.0.113.7");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }
}
