package com.wegotcha.backend.domain;

import com.wegotcha.backend.common.ManilaTime;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "applications", indexes = {
        @Index(name = "idx_app_job", columnList = "job_id"),
        @Index(name = "idx_app_applicant", columnList = "applicant_id"),
        @Index(name = "idx_app_status", columnList = "status")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Application {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne
    private JobPost job;
    @ManyToOne
    private User applicant;
    @Column(length = 2000)
    private String pitch;
    /** The gigster's own price, offered with the pitch. Null means "at the posted budget". */
    private Double quoteAmount;
    /** Posted budget the quotation replaced, put back if the offer dies before anyone is hired. */
    private Double agreedFromAmount;
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private ApplicationStatus status = ApplicationStatus.PENDING;
    @Builder.Default
    private LocalDateTime createdAt = ManilaTime.now();
    /** When status last changed (stamped by setStatus); starts the 6 h chat-close clock for REJECTED/CANCELLED. */
    private LocalDateTime statusChangedAt;
    private Long reportId;
    @Builder.Default
    private Boolean reportedByMe = false;

    /** Who put the current quoteAmount on the table. */
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private OfferEntry.Party offerBy;
    @Enumerated(EnumType.STRING)
    @Column(length = 24)
    private OfferStatus offerStatus;
    /** Counteroffers made so far (the applicant's opening price is round 0). */
    @Builder.Default
    private Integer offerRound = 0;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private List<OfferEntry> offerHistory = new ArrayList<>();

    public void setStatus(ApplicationStatus next) {
        if (next != status) statusChangedAt = ManilaTime.now();
        status = next;
    }

    /** Index of the pending offer in offerHistory. History only grows, so the index is a stable offer id. */
    public Integer activeOfferId() {
        if (offerHistory == null) return null;
        for (int i = offerHistory.size() - 1; i >= 0; i--) {
            if (offerHistory.get(i).getStatus() == OfferEntry.Status.PENDING) return i;
        }
        return null;
    }

    /** Puts a new price on the table. The previous pending price is superseded, not rejected. */
    public void propose(OfferEntry.Party by, double amount, String note) {
        List<OfferEntry> history = new ArrayList<>(offerHistory == null ? List.of() : offerHistory);
        Integer active = activeOfferId();
        if (active != null) history.get(active).setStatus(OfferEntry.Status.SUPERSEDED);
        history.add(new OfferEntry(by, amount, note, ManilaTime.now().toString(), OfferEntry.Status.PENDING));
        offerHistory = history; // new list so Hibernate always sees the JSON as dirty
        offerBy = by;
        quoteAmount = amount;
        offerStatus = by == OfferEntry.Party.POSTER ? OfferStatus.PENDING_APPLICANT : OfferStatus.PENDING_POSTER;
    }

    /** Ends the pending offer: ACCEPTED closes the negotiation as agreed, anything else as rejected. */
    public void closeOffer(OfferEntry.Status how) {
        Integer active = activeOfferId();
        if (active == null) return;
        List<OfferEntry> history = new ArrayList<>(offerHistory);
        history.get(active).setStatus(how);
        offerHistory = history;
        offerStatus = how == OfferEntry.Status.ACCEPTED ? OfferStatus.ACCEPTED : OfferStatus.REJECTED;
    }

    /** Takes back the pending offer and puts the other party's previous price back on the table. */
    public boolean withdrawOffer() {
        Integer active = activeOfferId();
        if (active == null || active == 0) return false;
        List<OfferEntry> history = new ArrayList<>(offerHistory);
        history.get(active).setStatus(OfferEntry.Status.WITHDRAWN);
        OfferEntry.Party withdrawer = history.get(active).getSenderRole();
        for (int i = active - 1; i >= 0; i--) {
            OfferEntry previous = history.get(i);
            if (previous.getStatus() == OfferEntry.Status.SUPERSEDED && previous.getSenderRole() != withdrawer) {
                previous.setStatus(OfferEntry.Status.PENDING);
                offerHistory = history;
                offerBy = previous.getSenderRole();
                quoteAmount = previous.getAmount();
                offerStatus = offerBy == OfferEntry.Party.POSTER ? OfferStatus.PENDING_APPLICANT : OfferStatus.PENDING_POSTER;
                return true;
            }
        }
        return false;
    }
}