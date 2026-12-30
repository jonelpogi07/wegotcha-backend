package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminPhoneCheckDTO;
import com.wegotcha.backend.dto.PhoneCheckDTO;
import com.wegotcha.backend.repository.PhoneCodeRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;

/** Phone check without an SMS service: an admin texts each code from their own phone. */
@Service
@RequiredArgsConstructor
public class PhoneCheckService {
    static final int VALID_HOURS = 24;
    static final int MAX_TRIES = 5;
    static final int MAX_REQUESTS_PER_DAY = 3;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PhoneCodeRepository codes;
    private final UserRepository users;
    private final NotificationService notifications;
    private final CurrentUser currentUser;

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }
    private static LocalDateTime dayAgo() { return ManilaTime.now().minusHours(VALID_HOURS); }
    private static boolean verified(User u) { return Boolean.TRUE.equals(u.getPhoneVerified()); }

    @Transactional(readOnly = true)
    public PhoneCheckDTO mine() {
        User u = currentUser.requireNonAdmin();
        if (verified(u)) return new PhoneCheckDTO("VERIFIED", u.getPhone());
        return new PhoneCheckDTO(codes.findByUserIdAndCodeIsNotNull(u.getId()).map(PhoneCheckService::status).orElse("NONE"), u.getPhone());
    }

    private static String status(PhoneCode p) {
        if (p.getSentAt() == null) return "REQUESTED";
        return p.getSentAt().isAfter(dayAgo()) ? "SENT" : "NONE";
    }

    /** 0917... and +63917... are the same number, so they are stored one way. Empty is null, because numbers are unique. */
    public static String normalize(String raw) {
        return raw == null || raw.isBlank() ? null : raw.trim().replaceFirst("^\\+63", "0");
    }

    /** Checked before every order, post and booking: whoever does the work must be able to call, and a paused user cannot start one. */
    public static void requirePhone(User u) {
        CurrentUser.requireNotPaused(u);
        if (normalize(u.getPhone()) == null) throw bad("Add your mobile number first. If you do not see where, update your app.");
    }

    @Transactional
    public PhoneCheckDTO save(String raw) {
        User u = users.findByIdForUpdate(currentUser.requireNonAdmin().getId()).orElseThrow();
        if (verified(u)) throw conflict("Your phone number is already verified. Contact support to change it.");
        String phone = normalize(raw);
        if (!phone.equals(u.getPhone())) {
            if (users.existsByPhone(phone)) throw conflict("Phone number is already registered");
            u.setPhone(phone);
            try {
                users.saveAndFlush(u);
            } catch (DataIntegrityViolationException e) { // someone else saved it in the same moment
                throw conflict("Phone number is already registered");
            }
            // A code texted to the old number must not verify the new one.
            codes.findOpenForUpdate(u.getId()).ifPresent(p -> { p.setCode(null); codes.save(p); });
        }
        return new PhoneCheckDTO(codes.findByUserIdAndCodeIsNotNull(u.getId()).map(PhoneCheckService::status).orElse("NONE"), phone);
    }

    @Transactional
    public PhoneCheckDTO request() {
        // Locked, so a double tap cannot make two codes.
        User u = users.findByIdForUpdate(currentUser.requireNonAdmin().getId()).orElseThrow();
        if (verified(u)) throw conflict("Your phone number is already verified");
        if (u.getPhone() == null || u.getPhone().isBlank()) throw bad("Add your mobile number first.");
        PhoneCode open = codes.findOpenForUpdate(u.getId()).orElse(null);
        if (open != null && open.getSentAt() == null) return new PhoneCheckDTO("REQUESTED", u.getPhone());
        if (codes.countByUserIdAndCreatedAtAfter(u.getId(), dayAgo()) >= MAX_REQUESTS_PER_DAY)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "You asked for 3 codes today. Please try again tomorrow.");
        if (open != null) {
            open.setCode(null);
            codes.saveAndFlush(open); // the one-open-code index must see this first
        }
        PhoneCode saved = codes.save(PhoneCode.builder().user(u).code(String.format("%06d", RANDOM.nextInt(1_000_000))).build());
        for (User admin : users.findByRole(Role.ADMIN)) {
            if (Boolean.FALSE.equals(admin.getEnabled())) continue;
            notifications.notify(admin, u, NotificationType.ACCOUNT, "Phone number to verify",
                    name(u) + " is waiting for a code.", "/admin?tab=phones", "phone-check-new:" + saved.getId());
        }
        return new PhoneCheckDTO("REQUESTED", u.getPhone());
    }

    /** A wrong try must still be counted, so the refusal does not undo it. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public PhoneCheckDTO confirm(String typed) {
        // The user is locked first, as in save and request, so the number cannot change halfway.
        User u = users.findByIdForUpdate(currentUser.requireNonAdmin().getId()).orElseThrow();
        PhoneCode p = codes.findOpenForUpdate(u.getId()).filter(x -> "SENT".equals(status(x)))
                .orElseThrow(() -> conflict("This code has ended. Ask for a new one."));
        if (!p.getCode().equals(typed.replaceAll("\\s", ""))) {
            p.setTries(p.getTries() + 1);
            boolean locked = p.getTries() >= MAX_TRIES;
            if (locked) p.setCode(null);
            codes.save(p);
            throw locked ? conflict("Too many wrong tries. Ask for a new code.") : bad("That code is not correct. Check the text and try again.");
        }
        p.setCode(null);
        codes.save(p);
        u.setPhoneVerified(true);
        users.save(u);
        return new PhoneCheckDTO("VERIFIED", u.getPhone());
    }

    /** shortcut: the first 100 only, add pages when more wait at once. */
    @Transactional(readOnly = true)
    public List<AdminPhoneCheckDTO> open() {
        return codes.findOpen(dayAgo(), PageRequest.of(0, 100)).stream().map(PhoneCheckService::toAdminDto).toList();
    }

    @Transactional
    public AdminPhoneCheckDTO markSent(Long id) {
        PhoneCode p = codes.findById(id).filter(x -> x.getCode() != null)
                .orElseThrow(() -> conflict("This code is no longer needed. Refresh the list."));
        if (p.getSentAt() == null) {
            p.setSentAt(ManilaTime.now());
            codes.save(p);
            notifications.notify(p.getUser(), null, NotificationType.ACCOUNT, "Your code was sent",
                    "Check your text messages, then type the 6-digit code. It works for 24 hours.", "/verify-phone", "phone-check:" + id);
        }
        return toAdminDto(p);
    }

    private static AdminPhoneCheckDTO toAdminDto(PhoneCode p) {
        return new AdminPhoneCheckDTO(p.getId(), p.getUser().getId(), name(p.getUser()), p.getUser().getPhone(),
                p.getCode(), p.getCreatedAt(), p.getSentAt());
    }

    private static String name(User u) {
        return ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).trim();
    }
}
