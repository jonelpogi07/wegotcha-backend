package com.wegotcha.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.mock.web.MockHttpServletRequest;


import static org.junit.jupiter.api.Assertions.*;

/** The API is called from browsers, so a wrong origin list either breaks the app or opens it up. */
class SecurityConfigCorsTest {

    private static CorsConfiguration configFor(String origins) {
        SecurityConfig config = new SecurityConfig(null);
        ReflectionTestUtils.setField(config, "allowedOrigins", origins);
        CorsConfigurationSource source = config.corsSource();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/jobs");
        return source.getCorsConfiguration(request);
    }

    @Test
    void allowsTheDeployedFrontendAndNothingElse() {
        CorsConfiguration c = configFor("http://localhost:5173, https://kanto-jobs-v2.vercel.app");

        assertEquals("https://kanto-jobs-v2.vercel.app", c.checkOrigin("https://kanto-jobs-v2.vercel.app"));
        assertNull(c.checkOrigin("https://evil.example.com"));
        assertNull(c.checkOrigin("https://kanto-jobs.vercel.app.evil.example.com"));
        assertFalse(Boolean.TRUE.equals(c.getAllowCredentials()));
    }

    @Test
    void refusesWildcardOrigins() {
        assertThrows(IllegalStateException.class, () -> configFor("*"));
        assertThrows(IllegalStateException.class, () -> configFor("https://kanto-jobs-v2.vercel.app,*"));
        assertThrows(IllegalStateException.class, () -> configFor("  "));
    }
}
