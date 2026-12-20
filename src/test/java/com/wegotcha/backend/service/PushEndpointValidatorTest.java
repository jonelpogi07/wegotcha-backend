package com.wegotcha.backend.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PushEndpointValidatorTest {
    @Test
    void acceptsRealPushServices() {
        assertTrue(PushEndpointValidator.isValid("https://fcm.googleapis.com/fcm/send/abc"));
        assertTrue(PushEndpointValidator.isValid("https://updates.push.services.mozilla.com/wpush/v2/abc"));
        assertTrue(PushEndpointValidator.isValid("https://web.push.apple.com/abc"));
        assertTrue(PushEndpointValidator.isValid("https://wns2-par02p.notify.windows.com/w/?token=x"));
    }

    @Test
    void rejectsEverythingElse() {
        for (String bad : new String[]{
                "http://fcm.googleapis.com/x", "https://169.254.169.254/x", "https://localhost/x",
                "https://fcm.googleapis.com.evil.com/x", "https://evil.com/?h=fcm.googleapis.com",
                "https://user@fcm.googleapis.com/x", "https://fcm.googleapis.com/" + "a".repeat(1001),
                "not a uri ::", "", null}) {
            assertFalse(PushEndpointValidator.isValid(bad), String.valueOf(bad));
        }
    }
}
