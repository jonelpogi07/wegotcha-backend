package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import jakarta.persistence.PostPersist;
import jakarta.persistence.PostUpdate;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;

/**
 * Listens to the records an admin must answer, so no code that saves one can forget the alert.
 * It must not use a repository: the database layer creates it while starting. AdminAlertNotifier does the rest.
 */
@RequiredArgsConstructor
public class AdminAlerts {
    /** {@code what} follows the person's name; {@code key} stops the same alert from going out twice. */
    public record Alert(Long userId, String title, String what, String link, String key) {}

    /** A report was saved: tells the person who sent it that it arrived. */
    public record ReportReceived(Long reporterId, Long reportId) {}

    private final ApplicationEventPublisher publisher;

    @PostPersist
    void created(Object o) {
        if (o instanceof GigcoinTopupRequest t) send(t.getUser(), "New top-up to check", "sent a GigCoin payment.", "topups", "topup-new:" + t.getId());
        else if (o instanceof PartnerRider r) rider(r);
        else if (o instanceof Merchant m) send(m.getOwner(), "New store to review", "wants to open a store.", "merchants", "store-new:" + m.getId());
        else if (o instanceof ServiceProvider p) send(p.getOwner(), "New service to review", "wants to offer a service.", "services", "service-new:" + p.getId());
        else if (o instanceof Property p) property(p);
        else if (o instanceof Report r) {
            send(r.getReporter(), "New report", "sent a report.", complaint(r) ? "reports" : "disputes", "report-new:" + r.getId());
            if (r.getReporter() != null) publisher.publishEvent(new ReportReceived(r.getReporter().getId(), r.getId()));
        }
        else if (o instanceof Appeal a) send(a.getAppellant(), "New appeal", "answered a report.", "disputes", "appeal-new:" + a.getId());
    }

    /** Only riders and properties can go back to waiting after a first answer. */
    @PostUpdate
    void changed(Object o) {
        if (o instanceof PartnerRider r && r.getStatus() == PartnerRiderStatus.PENDING_ADMIN) rider(r);
        else if (o instanceof Property p && !Boolean.TRUE.equals(p.getIsVerified()) && Boolean.TRUE.equals(p.getIsActive())) property(p);
        else if (o instanceof StayBooking b && b.getFlaggedAt() != null) stay(b);
        else if (o instanceof JobPost j && j.getFlaggedAt() != null) gig(j);
    }

    /** The time is in the key, so a later save of a marked record stays quiet and a new mark is told. */
    private void stay(StayBooking b) {
        String id = " stay #" + b.getId();
        send(b.getGuest(), "Stay to check", switch (b.getFlagReason()) {
            case StayBooking.REFUND_DUE -> "should get the downpayment back for" + id + ".";
            case StayBooking.GUEST_SAYS_STAYED -> "says they were at" + id + ", but the host says no.";
            default -> "is a guest in" + id + " and one side was suspended.";
        }, "stays&show=check", "stay-check:" + b.getId() + ":" + b.getFlaggedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    private void gig(JobPost j) {
        send(j.getPoster(), "Gig to check", switch (j.getFlagReason()) {
            case JobPost.NOT_FINISHED -> "said 3 times that \"" + j.getTitle() + "\" is not finished.";
            case JobPost.HAPPENED_DISPUTE -> "and the worker do not agree if \"" + j.getTitle() + "\" happened.";
            case JobPost.HOURS_CHECK -> "posted \"" + j.getTitle() + "\", and its hours are missing or not agreed.";
            default -> "posted \"" + j.getTitle() + "\", which had started when one side was suspended.";
        }, "gigs&show=check", "gig-check:" + j.getId() + ":" + j.getFlaggedAt().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
    }

    /** Reports about a person or a listing have their own page; gig and chat reports are disputes. */
    private static boolean complaint(Report r) {
        return r.getType() == ReportType.USER_REPORT || r.getType() == ReportType.LISTING_REPORT;
    }

    private void rider(PartnerRider r) {
        send(r.getUser(), "New rider to review", "wants to be a rider.", "riders", "rider-new:" + r.getId() + ":" + r.getUpdatedAt());
    }

    // shortcut: one alert a day per property, so edits while it waits stay quiet; use a "sent for review" time if owners resend more often.
    private void property(Property p) {
        send(p.getOwner(), "New property to review", "wants to list a property.", "properties", "property-new:" + p.getId() + ":" + ManilaTime.today());
    }

    private void send(User from, String title, String what, String tab, String key) {
        publisher.publishEvent(new Alert(from == null ? null : from.getId(), title, what, "/admin?tab=" + tab, key));
    }
}
