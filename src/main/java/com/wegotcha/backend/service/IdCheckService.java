package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminIdCheckDTO;
import com.wegotcha.backend.dto.IdCheckDTO;
import com.wegotcha.backend.repository.IdCheckRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/** Everyone who earns sends an ID and selfie once. An admin decides; the photos are deleted right after. */
@Slf4j
@Service
public class IdCheckService {
    static final int REVIEW_DAYS = 7;
    private static final String TOO_LATE = "We could not review it in time. Please send it again.";

    private final IdCheckRepository checks;
    private final UserRepository users;
    private final CloudinaryService cloudinary;
    private final NotificationService notifications;
    private final GigCoinLedgerService ledger;
    private final com.wegotcha.backend.repository.GigCoinTransactionRepository transactions;
    private final SystemSettingsService settings;
    private final CurrentUser currentUser;
    private final String key;

    public IdCheckService(IdCheckRepository checks, UserRepository users, CloudinaryService cloudinary,
                          NotificationService notifications, GigCoinLedgerService ledger,
                          com.wegotcha.backend.repository.GigCoinTransactionRepository transactions,
                          SystemSettingsService settings, CurrentUser currentUser, @Value("${app.id-check.key:}") String key) {
        this.checks = checks;
        this.users = users;
        this.cloudinary = cloudinary;
        this.notifications = notifications;
        this.ledger = ledger;
        this.transactions = transactions;
        this.settings = settings;
        this.currentUser = currentUser;
        this.key = key == null ? "" : key.trim();
        if (this.key.isEmpty()) log.error("ID_CHECK_KEY is not set: ID checks are refused until it is");
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }

    public IdCheckDTO mine() {
        User user = currentUser.requireNonAdmin();
        return checks.findFirstByUserIdOrderByIdDesc(user.getId())
                .map(c -> new IdCheckDTO(c.getStatus().name(), c.getReason()))
                .orElse(new IdCheckDTO("NONE", null));
    }

    /** Not one transaction: the uploads are slow and must not hold a database connection. */
    public IdCheckDTO submit(IdType type, String rawNumber, LocalDate birthDate, boolean consent, MultipartFile idPhoto, MultipartFile selfie) {
        User user = currentUser.requireNonAdmin();
        if (key.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ID checks are not open yet. Please try again later.");
        if (user.getIdVerifiedAt() != null) throw conflict("Your ID is already verified");
        if (!consent) throw bad("Agree to the ID check first");
        String number = normalizeNumber(rawNumber);
        if (number.length() < 5 || number.length() > 30) throw bad("Enter the ID number as it is on your ID");
        if (birthDate == null) throw bad("Enter your birth date");
        if (birthDate.isAfter(ManilaTime.today().minusYears(18))) throw bad("You must be 18 or older to earn on wegotcha.");
        if (letters(user.getFirstName()).isEmpty() || letters(user.getLastName()).isEmpty())
            throw bad("Add your first and last name to your profile first");
        if (checks.findFirstByUserIdOrderByIdDesc(user.getId()).filter(c -> c.getStatus() == IdCheckStatus.PENDING).isPresent())
            throw conflict("Your ID is already waiting for review");
        String idCode = code("id|" + number);
        if (checks.usedOnAnotherAccount(idCode, user.getId()))
            throw conflict("This ID is already used on another account. Use that account, or contact support.");

        String idKey = cloudinary.uploadPrivate(idPhoto);
        String selfieKey = null;
        IdCheck saved;
        try {
            selfieKey = cloudinary.uploadPrivate(selfie);
            saved = checks.saveAndFlush(IdCheck.builder().user(user).idType(type).idNumber(number).birthDate(birthDate)
                    .idPhoto(idKey).selfiePhoto(selfieKey).idCode(idCode).personCode(personCode(user, birthDate)).build());
        } catch (RuntimeException e) {
            discard(idKey);
            if (selfieKey != null) discard(selfieKey);
            if (e instanceof DataIntegrityViolationException) throw conflict("Your ID is already waiting for review");
            throw e;
        }
        for (User admin : users.findByRole(Role.ADMIN)) {
            if (Boolean.FALSE.equals(admin.getEnabled())) continue;
            notifications.notify(admin, user, NotificationType.ACCOUNT, "New ID to review",
                    fullName(user) + " sent an ID and selfie.", "/admin?tab=ids", "id-check-new:" + saved.getId());
        }
        return new IdCheckDTO(saved.getStatus().name(), null);
    }

    @Transactional(readOnly = true)
    public Page<AdminIdCheckDTO> list(IdCheckStatus status, int page) {
        Sort oldestFirst = Sort.by(status == IdCheckStatus.PENDING ? Sort.Order.asc("id") : Sort.Order.desc("id"));
        return checks.findByStatus(status, PageRequest.of(Math.max(page, 0), 20, oldestFirst)).map(this::toAdminDto);
    }

    /** Photos are only readable while the ID is waiting for a decision. */
    public byte[] photo(Long id, boolean selfie) {
        IdCheck c = checks.findById(id).filter(x -> x.getStatus() == IdCheckStatus.PENDING)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return cloudinary.readPrivate(selfie ? c.getSelfiePhoto() : c.getIdPhoto());
    }

    @Transactional
    public AdminIdCheckDTO approve(Long id) {
        IdCheck c = pending(id);
        User user = users.findByIdForUpdate(c.getUser().getId()).orElseThrow();
        if (Boolean.FALSE.equals(user.getEnabled())) throw conflict("This account is suspended or deleted");
        if (!Boolean.TRUE.equals(user.getPhoneVerified()))
            throw conflict("Their phone number is not verified yet. Send their code in Phone codes first.");
        if (!personCode(user, c.getBirthDate()).equals(c.getPersonCode()))
            throw conflict("They changed their name after sending this. Reject it and ask them to send it again.");
        if (checks.usedOnAnotherAccount(c.getIdCode(), user.getId()))
            throw conflict("This ID is already approved on another account");

        int bonus = settings.getNewAccountFreeGigCoins();
        boolean hadBonus = transactions.existsByUserIdAndTypeAndAmountGreaterThan(user.getId(), TransactionType.SIGNUP_BONUS, 0)
                || checks.findMatches(user.getId(), c.getIdCode(), c.getPersonCode()).stream()
                    .anyMatch(m -> Boolean.TRUE.equals(m.getBonusGiven()));
        c.setStatus(IdCheckStatus.APPROVED);
        // An older account that got its coins at sign-up counts too, or deleting it would earn them again.
        c.setBonusGiven(hadBonus || bonus > 0);
        c.clearPersonalData();
        decided(c);
        checks.saveAndFlush(c); // the unique index answers a second approval of the same ID before any coins move
        user.setIdVerifiedAt(ManilaTime.now());
        boolean pay = bonus > 0 && !hadBonus;
        if (pay) ledger.creditUser(user, bonus, TransactionType.SIGNUP_BONUS, "Welcome bonus: " + bonus + " free GigCoins", null, "system");
        else users.save(user);
        notifications.notify(user, null, NotificationType.ACCOUNT, "Your ID is verified",
                "You can start earning now." + (pay ? " We added " + bonus + " free GigCoins." : ""), "/verify-id", "id-check:" + id);
        return toAdminDto(c);
    }

    @Transactional
    public AdminIdCheckDTO reject(Long id, String reason) {
        IdCheck c = pending(id);
        c.setStatus(IdCheckStatus.REJECTED);
        c.setReason(reason.trim());
        c.clearPersonalData();
        c.setIdCode(null);
        c.setPersonCode(null);
        decided(c);
        checks.save(c);
        notifications.notify(c.getUser(), null, NotificationType.ACCOUNT, "Your ID was not approved",
                c.getReason(), "/verify-id", "id-check:" + id);
        return toAdminDto(c);
    }

    /** Called inside the account deletion. Approved codes stay a year, so the same person is recognised if they return. */
    @Transactional
    public void accountDeleted(User user) {
        user.setIdVerifiedAt(null);
        for (IdCheck c : checks.findByUserId(user.getId())) {
            c.setAccountDeletedAt(ManilaTime.now());
            if (c.getStatus() != IdCheckStatus.APPROVED) {
                c.setStatus(IdCheckStatus.REJECTED);
                c.clearPersonalData();
                c.setIdCode(null);
                c.setPersonCode(null);
            }
            checks.save(c);
        }
    }

    /** Right after an answer, without making the admin wait; the half-hour run repeats what fails. */
    @Async
    public void sweepSoon() {
        sweep();
    }

    /** The only place that deletes photos, so a failed delete is simply tried again. */
    @Scheduled(fixedRate = 1_800_000)
    public void sweep() {
        for (IdCheck c : checks.findTop50ByStatusAndCreatedAtBefore(IdCheckStatus.PENDING, ManilaTime.now().minusDays(REVIEW_DAYS))) {
            if (checks.expire(c.getId(), TOO_LATE) == 0) continue;
            notifications.notify(c.getUser(), null, NotificationType.ACCOUNT, "Please send your ID again", TOO_LATE, "/verify-id", "id-check:" + c.getId());
        }
        for (IdCheck c : checks.findTop50ByStatusNotAndIdPhotoIsNotNull(IdCheckStatus.PENDING)) {
            try {
                cloudinary.deletePrivate(c.getIdPhoto());
                cloudinary.deletePrivate(c.getSelfiePhoto());
                checks.clearPhotos(c.getId());
            } catch (RuntimeException e) {
                log.warn("Could not delete the photos of ID check {}, will try again", c.getId(), e);
            }
        }
        checks.deleteOldRecords(ManilaTime.now().minusYears(1));
    }

    private void discard(String photo) {
        try {
            cloudinary.deletePrivate(photo);
        } catch (RuntimeException e) {
            log.error("Could not delete unused ID photo {}", photo, e);
        }
    }

    private IdCheck pending(Long id) {
        IdCheck c = checks.findByIdForUpdate(id).orElseThrow();
        if (c.getStatus() != IdCheckStatus.PENDING) throw conflict("This ID was already reviewed");
        return c;
    }

    private void decided(IdCheck c) {
        c.setReviewedBy(currentUser.get().getId());
        c.setReviewedAt(ManilaTime.now());
    }

    private AdminIdCheckDTO toAdminDto(IdCheck c) {
        List<AdminIdCheckDTO.Match> matches = c.getStatus() != IdCheckStatus.PENDING ? List.of()
                : checks.findMatches(c.getUser().getId(), c.getIdCode(), c.getPersonCode()).stream()
                    .map(m -> new AdminIdCheckDTO.Match(m.getUser().getId(), fullName(m.getUser()), m.getIdType(),
                        c.getIdCode().equals(m.getIdCode()), c.getPersonCode().equals(m.getPersonCode()),
                        // A deleted account is disabled too, so only a live one counts as banned.
                        m.getAccountDeletedAt() == null && Boolean.FALSE.equals(m.getUser().getEnabled()),
                        m.getAccountDeletedAt(), Boolean.TRUE.equals(m.getBonusGiven())))
                    .toList();
        return new AdminIdCheckDTO(c.getId(), c.getUser().getId(), fullName(c.getUser()), c.getStatus(), c.getIdType(), c.getIdNumber(),
                c.getBirthDate(), c.getReason(), c.getCreatedAt(), c.getReviewedAt(),
                c.getStatus() == IdCheckStatus.PENDING, matches);
    }

    private static String fullName(User u) {
        return ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
    }

    static String normalizeNumber(String s) {
        return s == null ? "" : s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /** "Dela Peña" and "DELA PENA" are the same name. */
    public static String letters(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFD).toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private String personCode(User u, LocalDate birthDate) {
        return code("person|" + letters(u.getFirstName()) + letters(u.getLastName()) + "|" + birthDate);
    }

    /** Keyed, because plain hashes of ID numbers and birth dates can be guessed. Changing the key breaks every match. */
    private String code(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
