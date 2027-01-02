package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the "download my data" JSON. It never includes the password hash, the
 * token version, or another user's email/phone/home pin.
 */
@Service
@RequiredArgsConstructor
public class AccountExportService {
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final ReviewRepository reviewRepo;
    private final GigCoinTransactionRepository ledgerRepo;
    private final ChatMessageRepository chatRepo;
    private final FavoriteRepository favoriteRepo;
    private final SavedPinRepository savedPinRepo;
    private final InviteService invites;
    private final ChatPhotoRepository chatPhotoRepo;

    @Transactional(readOnly = true)
    public Map<String, Object> export(User u) {
        Map<String, Object> out = new LinkedHashMap<>();

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("id", u.getId());
        profile.put("email", u.getEmail());
        profile.put("firstName", u.getFirstName());
        profile.put("lastName", u.getLastName());
        profile.put("phone", u.getPhone());
        profile.put("viberNumber", u.getViberNumber());
        profile.put("whatsappNumber", u.getWhatsappNumber());
        profile.put("messengerUsername", u.getMessengerUsername());
        profile.put("telegram", u.getTelegram());
        profile.put("barangay", u.getBarangay());
        profile.put("city", u.getCity());
        profile.put("bio", u.getBio());
        profile.put("profileImage", u.getProfileImage());
        profile.put("role", u.getRole());
        profile.put("gigCoins", u.getGigCoins());
        profile.put("completedGigs", u.getCompletedGigs());
        profile.put("ratingAverage", u.getRatingAverage());
        profile.put("ratingCount", u.getRatingCount());
        profile.put("createdAt", u.getCreatedAt());
        profile.put("acceptedTermsVersion", u.getAcceptedTermsVersion());
        profile.put("acceptedTermsAt", u.getAcceptedTermsAt());
        profile.put("showActive", u.getShowActive());
        profile.put("lastSeenAt", u.getLastSeenAt());
        profile.put("idVerifiedAt", u.getIdVerifiedAt());
        profile.put("gcashAccountName", u.getGcashAccountName());
        profile.put("gcashNumber", u.getGcashNumber());
        profile.put("gcashQrUrl", u.getGcashQrUrl());
        out.put("profile", profile);

        out.put("postedGigs", jobRepo.findByPosterId(u.getId(), org.springframework.data.domain.Pageable.ofSize(500))
            .getContent().stream().map(j -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", j.getId());
                m.put("title", j.getTitle());
                m.put("description", j.getDescription());
                m.put("category", j.getCategory());
                m.put("status", j.getStatus());
                m.put("amount", j.getAmount());
                m.put("createdAt", j.getCreatedAt());
                return m;
            }).toList());

        out.put("applications", applicationRepo.findByApplicantId(u.getId()).stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("jobId", a.getJob() != null ? a.getJob().getId() : null);
            m.put("status", a.getStatus());
            m.put("pitch", a.getPitch());
            m.put("quoteAmount", a.getQuoteAmount());
            m.put("createdAt", a.getCreatedAt());
            return m;
        }).toList());

        out.put("reviewsGiven", reviewMaps(reviewRepo.findByReviewerId(u.getId()), true));
        out.put("reviewsReceived", reviewMaps(reviewRepo.findByRevieweeId(u.getId()), false));

        out.put("gigCoinTransactions", ledgerRepo.findByUserIdOrderByCreatedAtAsc(u.getId()).stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("type", t.getType());
            m.put("amount", t.getAmount());
            m.put("balanceAfter", t.getBalanceAfter());
            m.put("description", t.getDescription());
            m.put("createdAt", t.getCreatedAt());
            return m;
        }).toList());

        // Messages I sent. The other party appears by id only: their contact details are their data.
        out.put("chatMessagesSent", chatRepo.findBySenderIdOrderByCreatedAtAsc(u.getId()).stream().map(m -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", m.getId());
            row.put("threadId", m.getThreadId());
            row.put("body", m.getBody());
            row.put("createdAt", m.getCreatedAt());
            return row;
        }).toList());

        // From the photo records, so what staff sent under a business's name is listed for them.
        out.put("chatPhotosSent", chatPhotoRepo.findByUserIdOrderByIdAsc(u.getId()).stream().filter(p -> p.getMessageId() != null).map(p -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("threadId", p.getThreadId());
            row.put("url", p.getDeletedAt() == null ? p.getUrl() : null); // null once deleted
            row.put("createdAt", p.getCreatedAt());
            return row;
        }).toList());

        out.put("savedPlaces", favoriteRepo.findByUserIdOrderByIdDesc(u.getId()).stream()
            .map(f -> Map.of("kind", f.getKind(), "id", f.getBusinessId(), "savedAt", f.getCreatedAt())).toList());
        out.put("savedPins", savedPinRepo.findByUserIdOrderByNameAscIdAsc(u.getId()).stream().map(com.wegotcha.backend.dto.SavedPinDTO::from).toList());
        out.put("invitesAndPromoCodes", invites.export(u.getId()));

        return out;
    }

    private static List<Map<String, Object>> reviewMaps(List<Review> reviews, boolean given) {
        return reviews.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("workType", r.getWorkType());
            m.put("workId", r.getWorkId());
            m.put("rating", r.getRating());
            m.put("comment", r.getComment());
            m.put("createdAt", r.getCreatedAt());
            m.put(given ? "revieweeId" : "reviewerId",
                given ? r.getRevieweeId() : (r.getReviewer() != null ? r.getReviewer().getId() : null));
            return m;
        }).toList();
    }
}
