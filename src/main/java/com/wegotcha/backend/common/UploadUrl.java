package com.wegotcha.backend.common;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;

/** Stored document/image links must point at our own Cloudinary uploads. */
@Component
public class UploadUrl {
    private static final String HOST = "res.cloudinary.com";
    private static final String MSG = "Upload the file again — the link isn't from our uploads";
    // Set once at startup from cloudinary.url (cloudinary://key:secret@CLOUD). Blank in plain unit tests.
    private static volatile String configuredCloud = "";

    @Value("${cloudinary.url:}")
    private String cloudinaryUrl;

    @PostConstruct
    void init() {
        configure(cloudinaryUrl);
        // A set-but-unparsable cloudinary.url would silently disable the cloud binding: refuse to start.
        if (cloudinaryUrl != null && !cloudinaryUrl.isBlank() && configuredCloud.isBlank())
            throw new IllegalStateException("cloudinary.url is set but no cloud name could be parsed from it");
    }

    public static String configuredCloudName() { return configuredCloud; }

    /** Public so tests that share a JVM with a Spring context can pin the cloud name. */
    public static void configure(String cloudinaryUrl) { configuredCloud = cloudNameOf(cloudinaryUrl); }

    /** Cloud name = the part after '@' in the Cloudinary URL; never touches key/secret. */
    public static String cloudNameOf(String cloudinaryUrl) {
        if (cloudinaryUrl == null) return "";
        int at = cloudinaryUrl.lastIndexOf('@');
        if (at < 0) return "";
        String s = cloudinaryUrl.substring(at + 1);
        int end = s.length();
        for (char c : new char[]{'?', '/'}) { int i = s.indexOf(c); if (i >= 0 && i < end) end = i; }
        return s.substring(0, end);
    }

    public static void requireUploadUrl(String url, boolean required) {
        requireUploadUrl(url, required, configuredCloud);
    }

    /** Null means "not sent", so the caller keeps what is there; an empty list clears it. */
    public static java.util.List<String> requirePhotos(java.util.List<String> urls, int max) {
        if (urls == null) return null;
        if (urls.size() > max) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You can add up to " + max + " photos");
        urls.forEach(u -> requireUploadUrl(u, true));
        return java.util.List.copyOf(urls);
    }

    /** shortcut: blank cloudName skips only the /<cloud>/ path check (https + host still enforced); in prod it is always set. */
    public static void requireUploadUrl(String url, boolean required, String cloudName) {
        if (url == null || url.isBlank()) {
            if (required) throw bad();
            return;
        }
        try {
            // The untrimmed string is validated and stored as-is: padding makes URI parsing fail, so it is refused.
            URI u = new URI(url);
            String path = u.getRawPath() == null ? "" : u.getRawPath();
            String lower = path.toLowerCase(java.util.Locale.ROOT);
            // Dot-segments / encoded (or double-encoded, %25) separators could be normalised by a CDN into another cloud.
            boolean traversal = lower.contains("..") || lower.contains("%2e") || lower.contains("%2f")
                    || lower.contains("%5c") || lower.contains("%25") || lower.contains("//");
            boolean cloudOk = cloudName == null || cloudName.isBlank() || path.startsWith("/" + cloudName + "/");
            if ("https".equals(u.getScheme()) && HOST.equals(u.getHost()) && u.getPort() == -1
                    && u.getRawUserInfo() == null && !traversal && cloudOk) return;
        } catch (java.net.URISyntaxException ignored) { }
        throw bad();
    }

    private static ResponseStatusException bad() { return new ResponseStatusException(HttpStatus.BAD_REQUEST, MSG); }
}
