package com.wegotcha.backend.domain;

import lombok.*;

/** One price in a poster–applicant negotiation, stored in Application.offerHistory (JSON). */
@Getter @Setter @NoArgsConstructor @AllArgsConstructor
public class OfferEntry {
    public enum Party { POSTER, APPLICANT }
    public enum Status { PENDING, SUPERSEDED, ACCEPTED, REJECTED, WITHDRAWN }

    private Party senderRole;
    private Double amount;
    private String note;
    /** Manila local time, ISO-8601. */
    private String createdAt;
    private Status status;

    public OfferEntry copy() {
        return new OfferEntry(senderRole, amount, note, createdAt, status);
    }
}
