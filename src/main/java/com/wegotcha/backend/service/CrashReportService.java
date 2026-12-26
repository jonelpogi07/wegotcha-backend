package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.dto.CrashReportRequest;
import com.wegotcha.backend.repository.CrashReportRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Keeps what broke, never who it happened to. Anyone can send one, so it is capped and cleaned. */
@Service
@RequiredArgsConstructor
public class CrashReportService {
    static final int KEEP_DAYS = 30;
    static final int MAX_DIFFERENT = 300;

    private final CrashReportRepository reports;

    public void add(CrashReportRequest r) {
        String message = clean(r.message(), 500);
        String place = clean(r.place(), 200);
        // Numbers differ from person to person (an order id, a line), so they do not make a new problem.
        String fingerprint = DeviceLoginService.hash(r.source() + "|" + message.replaceAll("\\d+", "#") + "|" + (place == null ? "" : place.replaceAll("\\d+", "#")));
        if (reports.count() >= MAX_DIFFERENT && !reports.existsByFingerprint(fingerprint)) return;
        reports.add(fingerprint, r.source(), clean(r.version(), 60), place, message, clean(r.stack(), 4000), ManilaTime.now());
    }

    /** Error texts can quote what was typed or sent, so contact details, keys and link details are taken out. */
    static String clean(String s, int max) {
        if (s == null) return null;
        String out = s.replace("\u0000", "")
            .replaceAll("eyJ[\\w-]+(\\.[\\w-]+)*", "[key]")
            .replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.-]+", "[email]")
            .replaceAll("(?<!\\d)(\\+?63|0)9\\d{2}[ -]?\\d{3}[ -]?\\d{4}(?!\\d)", "[phone]")
            .replaceAll("\\?[\\w%.~-]+=[^\\s)\"':]*", "?...")
            .replaceAll("(?<![\\w-])(?=[\\w-]*\\d)[\\w-]{32,}", "[key]").strip();
        return out.length() <= max ? out : out.substring(0, max);
    }

    @Scheduled(cron = "0 30 * * * *")
    public void sweep() {
        reports.deleteNotSeenSince(ManilaTime.now().minusDays(KEEP_DAYS));
    }
}
