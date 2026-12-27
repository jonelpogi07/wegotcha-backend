package com.wegotcha.backend.common;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ContactHandleTest {
    @Test void mobileNumbersAreSavedTheSameWay() {
        for (String raw : List.of("09171234567", "+63 917 123 4567", "639171234567", "0917-123-4567"))
            assertEquals("09171234567", ContactHandle.mobile(raw, "Viber"));
        assertNull(ContactHandle.mobile("  ", "Viber"));
        for (String raw : List.of("12345", "0917123456", "0917123456x", "+1 415 555 0100"))
            assertThrows(ResponseStatusException.class, () -> ContactHandle.mobile(raw, "Viber"), raw);
    }

    @Test void messengerTakesAUsernameOrAPastedLink() {
        for (String raw : List.of("juan.dc", " @juan.dc ", "m.me/juan.dc", "https://m.me/juan.dc?ref=x", "https://www.facebook.com/juan.dc/",
                "https://m.facebook.com/juan.dc?mibextid=ZbWKwL", "https://www.messenger.com/t/juan.dc", "HTTPS://Facebook.com/juan.dc"))
            assertEquals("juan.dc", ContactHandle.messenger(raw), raw);
        assertEquals("100012345", ContactHandle.messenger("https://www.facebook.com/profile.php?id=100012345&mibextid=x"));
        assertEquals("100012345", ContactHandle.messenger("https://www.facebook.com/profile.php?mibextid=x&id=100012345"));
        assertNull(ContactHandle.messenger("  "));
    }

    @Test void telegramTakesAUsernameALinkOrANumber() {
        for (String raw : List.of("juan_dc", "@juan_dc", " https://t.me/juan_dc/ ", "t.me/juan_dc?start=1", "https://telegram.me/juan_dc"))
            assertEquals("juan_dc", ContactHandle.telegram(raw), raw);
        for (String raw : List.of("09171234567", "+63 917 123 4567", "https://t.me/+639171234567"))
            assertEquals("09171234567", ContactHandle.telegram(raw), raw);
        assertNull(ContactHandle.telegram(" "));
        for (String raw : List.of("Juan Cruz", "https://t.me/+AbCdEf123", "https://t.me/joinchat/AbC", "https://evil.example/juan", "https://t.me/", "12345"))
            assertThrows(ResponseStatusException.class, () -> ContactHandle.telegram(raw), raw);
    }

    @Test void messengerRefusesNamesAndOtherLinks() {
        for (String raw : List.of("Juan Dela Cruz", "https://evil.example/juan", "https://www.facebook.com/share/1AbC/", "https://www.facebook.com/profile.php",
                "https://www.facebook.com/", "juan/../x", "javascript:alert(1)", "ab"))
            assertThrows(ResponseStatusException.class, () -> ContactHandle.messenger(raw), raw);
    }
}
