package com.wegotcha.backend.common;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cleans the Viber, WhatsApp, Messenger and Telegram contacts people type, because they end up inside links. Empty means removed. */
public final class ContactHandle {
    private static final Pattern FACEBOOK = Pattern.compile("^(?:https?://)?(?:[a-z]+\\.)?(?:m\\.me|messenger\\.com/t|facebook\\.com|fb\\.com|fb\\.me)/(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROFILE_ID = Pattern.compile("^profile\\.php\\?(?:.*&)?id=(\\d+).*$", Pattern.CASE_INSENSITIVE);

    private ContactHandle() {}

    public static String mobile(String raw, String app) {
        String number = raw.replaceAll("[\\s().-]", "").replaceFirst("^\\+?63", "0");
        if (number.isEmpty()) return null;
        if (!number.matches("09\\d{9}")) throw bad("Enter an 11-digit " + app + " number that starts with 09");
        return number;
    }

    /** A username, or a pasted Messenger or Facebook profile link. */
    public static String messenger(String raw) {
        String name = raw.trim();
        if (name.isEmpty()) return null;
        Matcher link = FACEBOOK.matcher(name);
        if (link.matches()) {
            name = link.group(1);
            Matcher id = PROFILE_ID.matcher(name);
            name = id.matches() ? id.group(1) : name.replaceFirst("[?#].*$", "").replaceFirst("/+$", "");
        }
        name = name.replaceFirst("^@", "");
        if (!name.matches("[A-Za-z0-9.-]{3,60}") || name.equalsIgnoreCase("profile.php")) {
            throw bad("Enter your Messenger username, or paste the link to your Facebook profile");
        }
        return name;
    }

    /** A username, a pasted t.me link, or a mobile number, since many people have no username. */
    public static String telegram(String raw) {
        String name = raw.trim().replaceFirst("(?i)^(https?://)?(www\\.)?(t|telegram)\\.me/", "").replaceFirst("[?#].*$", "").replaceFirst("/+$", "");
        if (raw.isBlank()) return null;
        if (name.matches("[+0-9][0-9\\s().-]*")) return mobile(name, "Telegram");
        name = name.replaceFirst("^@", "");
        if (!name.matches("[A-Za-z][A-Za-z0-9_]{3,31}")) throw bad("Enter your Telegram username or the mobile number you use there");
        return name;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
