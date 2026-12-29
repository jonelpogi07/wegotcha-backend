package com.wegotcha.backend.mapper;

import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.JobStatus;
import com.wegotcha.backend.domain.OfferEntry;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import java.util.List;

public final class ApplicationMapper {
    private ApplicationMapper() {}

    public static ApplicationDTO toDto(Application a) {
        User u = a.getApplicant();
        ApplicantDTO app = new ApplicantDTO();
        app.setId(u.getId());
        app.setFullName(((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim());
        app.setAvatarUrl(u.getProfileImage());
        app.setBarangay(u.getBarangay());
        app.setCity(u.getCity());
        app.setPhoneVerified(Boolean.TRUE.equals(u.getPhoneVerified()));
        app.setIdVerified(u.getIdVerifiedAt() != null);
        app.setRatingAverage(u.getRatingAverage() != null ? u.getRatingAverage() : 0.0);
        app.setRatingCount(u.getRatingCount() != null ? u.getRatingCount() : 0);
        app.setCompletedGigs(u.getCompletedGigs() != null ? u.getCompletedGigs() : 0);
        app.setSkills(List.of());
        app.setActiveMinutesAgo(com.wegotcha.backend.common.Presence.minutesAgo(u));

        JobPostDTO job = null;
        JobPost jp = a.getJob();
        if (jp != null) {
            job = new JobPostDTO();
            job.setId(jp.getId());
            job.setTitle(jp.getTitle());
            job.setCategory(jp.getCategory());
            job.setCompensationType(jp.getCompensationType());
            job.setAmount(jp.getAmount());
            job.setStatus(jp.getStatus());
            job.setArrivedAt(jp.getArrivedAt());
            job.setBarangay(jp.getBarangay());
            job.setCity(jp.getCity());
            job.setHasPlace(jp.getLocationLat() != null);
            job.setTiming(jp.getTiming());
            job.setScheduledAt(jp.getScheduledAt());
            job.setImages(jp.getImages());
            job.setCardColor(jp.getCardColor());
            job.setCardDesign(jp.getCardDesign());
            job.setIsNegotiable(jp.getIsNegotiable());
            // The exact place opens with the phone numbers: once both sides accepted.
            if (a.getStatus() == ApplicationStatus.ACCEPTED) {
                job.setLandmark(jp.getLandmark());
                if (jp.getLocationLat() != null) job.setLocation(new PinDTO(jp.getLocationLat(), jp.getLocationLng(), null));
            }
            job.setSourceType(jp.getSourceType());
            job.setVisibility(jp.getVisibility());
            job.setTargetProviderId(jp.getTargetProviderId());
            job.setTargetGigsterId(jp.getTargetGigsterId());
            job.setOrderItems(jp.getOrderItems());
            job.setItemSubtotal(jp.getItemSubtotal());
            job.setServiceFee(jp.getServiceFee());
            job.setIsScreened(Boolean.TRUE.equals(jp.getIsScreened()));
            User poster = jp.getPoster();
            if (poster != null) {
                job.setPoster(UserMapper.toSummary(poster));
            }
        }

        // Contact numbers only once both sides accepted; screening has in-app chat instead.
        ApplicationStatus status = a.getStatus() != null ? a.getStatus() : ApplicationStatus.PENDING;
        ContactInfoDTO applicantContact = null;
        ContactInfoDTO posterContact = null;
        if (status == ApplicationStatus.ACCEPTED) {
            User applicant = a.getApplicant();
            User poster = a.getJob().getPoster();

            applicantContact = new ContactInfoDTO();
            applicantContact.setPhoneNumber(applicant.getPhone());
            applicantContact.setViberNumber(applicant.getViberNumber());
            applicantContact.setWhatsappNumber(applicant.getWhatsappNumber());
            applicantContact.setMessengerUsername(applicant.getMessengerUsername());
            applicantContact.setTelegram(applicant.getTelegram());
            if (a.getJob().getStatus() == JobStatus.IN_PROGRESS && applicant.hasGcash()) {
                applicantContact.setGcashAccountName(applicant.getGcashAccountName());
                applicantContact.setGcashNumber(applicant.getGcashNumber());
                applicantContact.setGcashQrUrl(applicant.getGcashQrUrl());
            }

            posterContact = new ContactInfoDTO();
            posterContact.setPhoneNumber(poster.getPhone());
            posterContact.setViberNumber(poster.getViberNumber());
            posterContact.setWhatsappNumber(poster.getWhatsappNumber());
            posterContact.setMessengerUsername(poster.getMessengerUsername());
            posterContact.setTelegram(poster.getTelegram());
        }

        return ApplicationDTO.builder()
            .id(a.getId())
            .jobId(a.getJob().getId())
            .job(job)
            .applicant(app)
            .pitch(a.getPitch())
            .quoteAmount(a.getQuoteAmount())
            .status(status)
            .applicantContact(applicantContact)
            .posterContact(posterContact)
            .createdAt(a.getCreatedAt())
            .reportedByMe(a.getReportedByMe() != null && a.getReportedByMe())
            .offerBy(a.getOfferBy())
            .offerStatus(a.getOfferStatus())
            .offerRound(a.getOfferRound() != null ? a.getOfferRound() : 0)
            .maxOfferRounds(MAX_OFFER_ROUNDS)
            .activeOfferId(a.activeOfferId())
            // Copies: callers may redact these without touching the entity.
            .offerHistory(a.getOfferHistory() == null ? List.of()
                : a.getOfferHistory().stream().map(OfferEntry::copy).toList())
            .build();
    }

    /** Counteroffers allowed per poster–applicant pair. */
    public static final int MAX_OFFER_ROUNDS = 5;
}