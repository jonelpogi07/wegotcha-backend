package com.wegotcha.backend.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Notifications are written and stored in English. This turns one into Tagalog when it is shown or sent, using
 * notifications-tl.txt. Text that is not in the list is returned as it is.
 */
public final class NotificationTl {
    private static final Pattern SLOT = Pattern.compile("\\{(\\d)}|\\[(\\d)]");

    record Line(String english, String tagalog, Pattern pattern, List<String> slots) {
        String fill(Matcher m) {
            String out = tagalog;
            for (int i = 0; i < slots.size(); i++) {
                String value = m.group(i + 1);
                String slot = slots.get(i);
                // The marker keeps a name that itself contains "{1}" from being filled in again.
                out = out.replace(slot, "\u0000" + (slot.charAt(0) == '[' ? tl(value) : value).replace("{", "{\u0000") + "\u0000");
            }
            return out.replace("\u0000", "");
        }
    }

    static final List<Line> WHOLE = new ArrayList<>();
    /** Sentences that can follow any other text. */
    static final List<Line> TAILS = new ArrayList<>();

    static {
        try (InputStream in = NotificationTl.class.getResourceAsStream("/notifications-tl.txt")) {
            for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (raw.isBlank() || raw.startsWith("# ")) continue;
                boolean tail = raw.startsWith("+ ");
                String[] pair = (tail ? raw.substring(2) : raw).split(" = ", 2);
                (tail ? TAILS : WHOLE).add(line(pair[0].strip(), pair[1].strip(), tail));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private NotificationTl() {}

    private static Line line(String english, String tagalog, boolean tail) {
        StringBuilder regex = new StringBuilder();
        List<String> slots = new ArrayList<>();
        Matcher m = SLOT.matcher(english);
        int from = 0;
        while (m.find()) {
            regex.append(Pattern.quote(english.substring(from, m.start()))).append("(.+?)");
            slots.add(m.group());
            from = m.end();
        }
        regex.append(Pattern.quote(english.substring(from)));
        return new Line(english, tagalog, Pattern.compile((tail ? " " : "") + regex, Pattern.DOTALL), slots);
    }

    public static String tl(String english) {
        if (english == null || english.isBlank()) return english;
        String found = find(english.strip());
        return found == null ? english : found;
    }

    private static String find(String text) {
        // Endings first: a blank at the end of a whole line would swallow them.
        for (Line l : TAILS) {
            Matcher m = l.pattern().matcher(text);
            // The last place it fits, because the sentence must end the text.
            for (int i = text.lastIndexOf(' '); i > 0; i = text.lastIndexOf(' ', i - 1)) {
                m.region(i, text.length());
                if (!m.matches()) continue;
                String head = find(text.substring(0, i));
                if (head != null) return head + " " + l.fill(m);
            }
        }
        for (Line l : WHOLE) {
            Matcher m = l.pattern().matcher(text);
            if (m.matches()) return l.fill(m);
        }
        return null;
    }
}
