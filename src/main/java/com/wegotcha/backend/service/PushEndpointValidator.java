package com.wegotcha.backend.service;

import java.net.URI;
import java.util.List;
import java.util.Locale;

/** Only https endpoints on real push-service hosts are allowed (SSRF guard). Extend ALLOWED_HOSTS here. */
public final class PushEndpointValidator {
    static final List<String> ALLOWED_HOSTS = List.of(
            "fcm.googleapis.com", "push.services.mozilla.com", "notify.windows.com", "push.apple.com");
    public static final int MAX_LENGTH = 1000;

    private PushEndpointValidator() {}

    public static boolean isValid(String endpoint) {
        if (endpoint == null || endpoint.length() > MAX_LENGTH) return false;
        try {
            URI u = new URI(endpoint);
            String host = u.getHost();
            if (!"https".equals(u.getScheme()) || u.getUserInfo() != null || host == null) return false;
            String h = host.toLowerCase(Locale.ROOT);
            // "web.push.apple.com" is covered by the push.apple.com dot-suffix.
            return ALLOWED_HOSTS.stream().anyMatch(a -> h.equals(a) || h.endsWith("." + a));
        } catch (Exception e) {
            return false;
        }
    }
}
