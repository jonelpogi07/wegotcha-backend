package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Account deletion anonymizes the row instead of removing it, so ledger, orders and
 * reports keep their foreign keys. Rows that must not disappear block the deletion.
 */
@Service
@RequiredArgsConstructor
public class AccountDeletionService {
    public static final String DELETED_DISPLAY_FIRST = "Deleted";
    public static final String DELETED_DISPLAY_LAST = "user";

    // "Active" means the work is not finished: open or running.
    private static final List<JobStatus> ACTIVE_GIG_STATUSES = List.of(JobStatus.OPEN, JobStatus.IN_PROGRESS);
    public static final List<MerchantOrderStatus> ACTIVE_ORDER_STATUSES = List.of(
        MerchantOrderStatus.PENDING_MERCHANT, MerchantOrderStatus.SEARCHING_RIDER,
        MerchantOrderStatus.PENDING_PAYMENT, MerchantOrderStatus.PREPARING,
        MerchantOrderStatus.READY_FOR_PICKUP, MerchantOrderStatus.PICKED_UP);
    private static final List<StayStatus> ACTIVE_STAY_STATUSES = List.of(
        StayStatus.PENDING, StayStatus.AWAITING_PAYMENT, StayStatus.CONFIRMED, StayStatus.CHECKED_IN);
    private static final List<MerchantOrderStatus> RIDER_ORDER_STATUSES = List.of(
        MerchantOrderStatus.PENDING_PAYMENT, MerchantOrderStatus.PREPARING,
        MerchantOrderStatus.READY_FOR_PICKUP, MerchantOrderStatus.PICKED_UP);
    private static final List<ReportStatus> OPEN_REPORT_STATUSES = List.of(ReportStatus.PENDING, ReportStatus.APPEALED);

    private final UserRepository userRepo;
    private final JobPostRepository jobRepo;
    private final ApplicationRepository applicationRepo;
    private final MerchantOrderRepository merchantOrderRepo;
    private final StayBookingRepository stayRepo;
    private final ReportRepository reportRepo;
    private final AppealRepository appealRepo;
    private final PushSubscriptionRepository pushRepo;
    private final DevicePushTokenRepository deviceTokenRepo;
    private final NotificationMuteRepository notificationMuteRepo;
    private final PasswordEncoder passwordEncoder;
    private final AdminAuditService adminAuditService;
    private final GigCoinLedgerService ledgerService;
    private final MerchantRepository merchantRepo;
    private final ServiceProviderRepository serviceProviderRepo;
    private final PropertyRepository propertyRepo;
    private final GigsterServiceRepository gigsterServiceRepo;
    private final IdCheckService idChecks;
    private final BusinessStaffService staff;
    private final FavoriteRepository favoriteRepo;
    private final SavedPinRepository savedPinRepo;
    private final GoogleTokens googleTokens;
    private final com.wegotcha.backend.common.LoginThrottle throttle;
    private final PhotoUploadService photoUploads;
    private final GigcoinTopupRequestRepository topupRepo;
    private final PartnerRiderRepository riderRepo;
    private final DeviceLoginRepository deviceLoginRepo;
    private final PhoneCodeRepository phoneCodeRepo;
    private final OwedFeeRepository owedFees;

    @Transactional
    public void delete(User u, String password, boolean forfeitGigCoins) {
        // 403, not 401: the app treats any 401 as an expired session and would log the user out.
        throttle.checkAllowed(u.getEmail());
        if (password == null || !passwordEncoder.matches(password, u.getPassword())) {
            throttle.recordFailure(u.getEmail());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Password is incorrect");
        }
        erase(u, forfeitGigCoins);
    }

    /** For someone who joined with Google and has no password: they log in with Google again, just now. */
    @Transactional
    public void deleteWithGoogle(User u, String idToken, boolean forfeitGigCoins) {
        if (!googleTokens.verifyFresh(idToken).sub().equals(u.getGoogleSub())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Choose the Google account you use for wegotcha.");
        }
        erase(u, forfeitGigCoins);
    }

    private void erase(User u, boolean forfeitGigCoins) {
        LocalDateTime now = ManilaTime.now();
        // Before the GigCoins question: nobody should give up coins for a deletion that cannot happen yet.
        String hold = openMatter(u.getId());
        if (hold == null && u.getPausedUntil() != null && u.getPausedUntil().isAfter(now)) {
            hold = "Your account is paused. You can delete it after the pause ends.";
        }
        if (hold == null && reportRepo.existsDecidedAgainst(u.getId(), now.minusMonths(StrikeService.STRIKE_MONTHS))) {
            hold = "A report about you was confirmed in the last 6 months, so your account can't be deleted yet. Contact support if you have a question.";
        }
        if (hold != null) throw new ResponseStatusException(HttpStatus.CONFLICT, hold);
        int coins = u.getGigCoins() == null ? 0 : u.getGigCoins();
        if (coins > 0 && !forfeitGigCoins) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "You still have " + coins + " GigCoins. Confirm that you give them up: they will not be paid back.");
        }

        Long userId = u.getId();
        if (coins > 0) {
            // ADMIN_ADJUSTMENT reuses an allowed ledger type, so no change to the type check constraint is needed.
            ledgerService.debitUser(u, coins, TransactionType.ADMIN_ADJUSTMENT,
                "Forfeited on account deletion", null, "account-deletion");
        }
        deactivateListings(userId);
        staff.forgetPerson(userId);
        idChecks.accountDeleted(u);
        // These two links are cleared below; the files go with the rest, 30 days from now.
        photoUploads.record(userId, u.getProfileImage());
        photoUploads.record(userId, u.getGcashQrUrl());
        riderRepo.findByUserId(userId).ifPresent(r -> {
            r.setIsAvailable(false);
            r.setLastLat(null);
            r.setLastLng(null);
            riderRepo.save(r);
        });
        // Each user gets its own placeholder address so the unique email column never collides.
        u.setEmail("deleted-" + userId + "@deleted.invalid");
        u.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
        u.setGoogleSub(null);
        u.setFirstName(DELETED_DISPLAY_FIRST);
        u.setLastName(DELETED_DISPLAY_LAST);
        u.setPhone(null);
        u.setPhoneVerified(false);
        u.setBarangay(null);
        u.setCity(null);
        u.setHomeLat(null);
        u.setHomeLng(null);
        u.setGcashAccountName(null);
        u.setGcashNumber(null);
        u.setGcashQrUrl(null);
        u.setProfileImage(null);
        u.setBio(null);
        u.setLastSeenAt(null);
        u.setViberNumber(null);
        u.setWhatsappNumber(null);
        u.setMessengerUsername(null);
        u.setTelegram(null);
        u.setAvailableDays(null);
        u.setEnabled(false);
        u.setAcceptedTermsVersion(null);
        u.setAcceptedTermsAt(null);
        u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        u.setDeletedAt(now);
        u.setUpdatedAt(now);
        userRepo.save(u);

        for (PushSubscription s : pushRepo.findByUserId(userId)) {
            pushRepo.delete(s);
        }
        deviceTokenRepo.deleteByUserId(userId);
        notificationMuteRepo.deleteByUserId(userId);
        favoriteRepo.deleteByUserId(userId);
        savedPinRepo.deleteByUserId(userId);
        deviceLoginRepo.deleteByUserId(userId);
        phoneCodeRepo.deleteByUserId(userId);
        adminAuditService.record("DELETE_ACCOUNT", "USER", userId, "account anonymized and disabled by the owner");
    }

    /** What is still open with this person, in words for them, or null. Holds the deletion, and later the erasing. */
    public String openMatter(Long userId) {
        if (jobRepo.existsByPosterIdAndStatusIn(userId, ACTIVE_GIG_STATUSES)
                || applicationRepo.existsAcceptedForUserInJobStatuses(userId, ACTIVE_GIG_STATUSES)) {
            return "You have an active gig. Finish or cancel it before deleting your account.";
        }
        if (merchantOrderRepo.existsActiveForUser(userId, ACTIVE_ORDER_STATUSES)) {
            return "You have an active order. Wait for it to be delivered or cancel it first.";
        }
        if (merchantOrderRepo.existsForRiderUser(userId, RIDER_ORDER_STATUSES)) {
            return "You have an active delivery. Finish it before deleting your account.";
        }
        if (stayRepo.existsActiveForUser(userId, ACTIVE_STAY_STATUSES)) {
            return "You have an active booking. Cancel or finish it before deleting your account.";
        }
        if (reportRepo.existsOpenForUser(userId, OPEN_REPORT_STATUSES)
                || appealRepo.existsByAppellantIdAndStatus(userId, AppealStatus.PENDING)) {
            return "A report or appeal that involves you is still open. Wait for the admin decision.";
        }
        if (topupRepo.existsByUserIdAndStatus(userId, TopupStatus.PENDING)) {
            return "Your GigCoin top-up is still being checked. Wait for the admin decision.";
        }
        if (merchantOrderRepo.existsToCheckForUser(userId)) {
            return "An admin is still checking one of your orders. Wait for the decision.";
        }
        if (stayRepo.existsFlaggedForUser(userId)) {
            return "An admin is still checking one of your stays. Wait for the decision.";
        }
        if (jobRepo.existsFlaggedForUser(userId)) {
            return "An admin is still checking one of your gigs. Wait for the decision.";
        }
        long owed = owedFees.sumByUserId(userId);
        if (owed > 0) {
            return "You still owe " + owed + " GigCoins in system fees. Top up to pay them first.";
        }
        return null;
    }

    /** A disabled owner cannot serve customers, so their storefronts leave search and ordering. */
    private void deactivateListings(Long userId) {
        merchantRepo.findByOwnerId(userId).ifPresent(m -> { m.setIsActive(false); merchantRepo.save(m); staff.forget(BusinessKind.MERCHANT, m.getId()); });
        serviceProviderRepo.findByOwnerId(userId).ifPresent(p -> { p.setIsActive(false); serviceProviderRepo.save(p); staff.forget(BusinessKind.SERVICE, p.getId()); });
        for (Property p : propertyRepo.findByOwnerIdOrderByIdDesc(userId)) {
            p.setIsActive(false);
            propertyRepo.save(p);
            staff.forget(BusinessKind.PROPERTY, p.getId());
        }
        for (GigsterService g : gigsterServiceRepo.findByOwnerIdOrderBySortOrderAscIdAsc(userId)) {
            g.setIsActive(false);
            gigsterServiceRepo.save(g);
        }
    }
}
