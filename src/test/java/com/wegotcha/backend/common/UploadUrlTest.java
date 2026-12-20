package com.wegotcha.backend.common;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class UploadUrlTest {
    private static final String CLOUD = "db0yi0ryw";
    private static final String SEED = "https://res.cloudinary.com/db0yi0ryw/image/upload/v1796750924/kanto/users/user-21.jpg";

    private static void refused(String url, boolean required, String cloud) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> UploadUrl.requireUploadUrl(url, required, cloud));
        assertEquals(400, e.getStatusCode().value());
    }

    @Test void acceptsSeedCloudinaryUrl() { assertDoesNotThrow(() -> UploadUrl.requireUploadUrl(SEED, true, CLOUD)); }
    @Test void rejectsJavascriptUrl() { refused("javascript:alert(1)", true, CLOUD); }
    @Test void rejectsDataUrl() { refused("data:image/png;base64,AAAA", false, CLOUD); }
    @Test void rejectsOtherHost() { refused("https://evil.example/x.jpg", false, CLOUD); }
    @Test void rejectsHttp() { refused("http://res.cloudinary.com/db0yi0ryw/image/upload/x.jpg", false, CLOUD); }
    @Test void rejectsLookalikeHost() { refused("https://res.cloudinary.com.evil.example/db0yi0ryw/x.jpg", false, CLOUD); }
    @Test void rejectsUserinfoTrick() { refused("https://res.cloudinary.com@evil.example/db0yi0ryw/x.jpg", false, CLOUD); }
    @Test void rejectsOtherCloud() { refused("https://res.cloudinary.com/othercloud/image/upload/x.jpg", false, CLOUD); }
    @Test void blankPassesOnlyWhenOptional() {
        assertDoesNotThrow(() -> UploadUrl.requireUploadUrl(null, false, CLOUD));
        assertDoesNotThrow(() -> UploadUrl.requireUploadUrl("  ", false, CLOUD));
        refused(null, true, CLOUD);
        refused("", true, CLOUD);
    }
    @Test void unconfiguredCloudStillRequiresCloudinaryHostAndHttps() {
        assertDoesNotThrow(() -> UploadUrl.requireUploadUrl(SEED, true, ""));
        refused("https://evil.example/x.jpg", true, null);
    }
    @Test void cloudNameParsedFromCloudinaryUrl() {
        assertEquals("db0yi0ryw", UploadUrl.cloudNameOf("cloudinary://123:sec@db0yi0ryw"));
        assertEquals("db0yi0ryw", UploadUrl.cloudNameOf("cloudinary://123:sec@db0yi0ryw?secure=true"));
        assertEquals("", UploadUrl.cloudNameOf(null));
        assertEquals("", UploadUrl.cloudNameOf("garbage"));
    }

    @Test void rejectsTraversalAndEncodedSeparators() {
        refused("https://res.cloudinary.com/db0yi0ryw/../othercloud/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/%2e%2e/othercloud/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/%2E%2E/othercloud/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw%2fa/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw//x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/%252e%252e/othercloud/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/../othercloud/x.jpg", false, "");
    }
    @Test void rejectsMalformedAndOddForms() {
        refused("https://res.cloudinary.com\\@evil.example/db0yi0ryw/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/a b.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/a\nb.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw/a\tb.jpg", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw\\x.jpg", false, CLOUD);
        refused(" " + SEED, false, CLOUD);
        refused(SEED + " ", false, CLOUD);
        refused("HTTPS://res.cloudinary.com/db0yi0ryw/x.jpg", false, CLOUD);
        refused("https://RES.CLOUDINARY.COM/db0yi0ryw/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com:8443/db0yi0ryw/x.jpg", false, CLOUD);
        refused("https://res.cloudinary.com", false, CLOUD);
        refused("https://res.cloudinary.com/db0yi0ryw", false, CLOUD);
    }
    @Test void initFailsWhenUrlSetButCloudUnparsable() {
        UploadUrl bean = new UploadUrl();
        String prev = UploadUrl.configuredCloudName();
        try {
            org.springframework.test.util.ReflectionTestUtils.setField(bean, "cloudinaryUrl", "garbage");
            assertThrows(IllegalStateException.class, bean::init);
            org.springframework.test.util.ReflectionTestUtils.setField(bean, "cloudinaryUrl", "");
            assertDoesNotThrow(bean::init);
        } finally { UploadUrl.configure("cloudinary://k:s@" + prev); }
    }
}
