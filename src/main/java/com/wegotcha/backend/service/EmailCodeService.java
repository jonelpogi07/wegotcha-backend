package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.EmailCode;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.repository.EmailCodeRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;

/** Proves someone owns an email, before an account is made or a forgotten password is replaced. */
@Service
public class EmailCodeService {
    static final int VALID_MINUTES = 15;
    static final int MAX_TRIES = 5;
    static final int MAX_PER_EMAIL = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailCodeRepository codes;
    private final UserRepository users;
    private final EmailSender sender;
    private final int dailyLimit;

    public EmailCodeService(EmailCodeRepository codes, UserRepository users, EmailSender sender,
                            @Value("${app.email.daily-limit}") int dailyLimit) {
        this.codes = codes;
        this.users = users;
        this.sender = sender;
        this.dailyLimit = dailyLimit;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException tooMany(String m) { return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, m); }
    private static String key(String email) { return email.trim().toLowerCase(Locale.ROOT); }

    /** Not one transaction, so a slow email service never holds a database connection. */
    public void request(String rawEmail) {
        String email = key(rawEmail);
        if (users.existsByEmailIgnoreCase(email)) throw new ResponseStatusException(HttpStatus.CONFLICT, "This email already has an account. Log in instead.");
        send(email);
    }

    /** Says nothing when there is no account to reset, so the caller always gives the same answer. */
    public void requestReset(String rawEmail) {
        String email = key(rawEmail);
        if (users.findFirstByEmailIgnoreCase(email).filter(EmailCodeService::canReset).isPresent()) send(email);
    }

    /** Google already showed that this person signed in with the address, so it may have an account or not. */
    void sendForGoogle(String rawEmail) { send(key(rawEmail)); }

    /** An admin's password is changed only by the admin, inside the account. */
    static boolean canReset(com.wegotcha.backend.domain.User u) {
        return !Boolean.FALSE.equals(u.getEnabled()) && u.getRole() != Role.ADMIN;
    }

    private void send(String email) {
        LocalDateTime now = ManilaTime.now();
        boolean justSent = codes.findFirstByEmailOrderByIdDesc(email)
            .filter(c -> c.getCode() != null && c.getCreatedAt().isAfter(now.minusMinutes(1))).isPresent();
        if (justSent) return;
        if (codes.countByEmailAndCreatedAtAfter(email, now.minusDays(1)) >= MAX_PER_EMAIL)
            throw tooMany("You asked for too many codes. Please try again tomorrow.");
        if (codes.countByCreatedAtAfter(now.minusDays(1)) >= dailyLimit)
            throw tooMany("We cannot send more codes today. Please try again tomorrow.");
        EmailCode saved = codes.save(EmailCode.builder().email(email).code(String.format("%06d", RANDOM.nextInt(1_000_000))).build());
        try {
            sender.sendCode(email, saved.getCode());
        } catch (RuntimeException e) {
            codes.delete(saved);
            throw e;
        }
    }

    /** A wrong try must still be counted, so the refusal does not undo it. */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void consume(String email, String typed) {
        if (typed == null || typed.isBlank()) throw bad("Enter the code we emailed you. If you do not see it, update your app.");
        EmailCode c = codes.findLatestForUpdate(key(email))
            .filter(x -> x.getCode() != null && x.getCreatedAt().isAfter(ManilaTime.now().minusMinutes(VALID_MINUTES)))
            .orElseThrow(() -> bad("This code has ended. Tap Send again for a new one."));
        boolean right = c.getCode().equals(typed.replaceAll("\\s", ""));
        if (!right) c.setTries(c.getTries() + 1);
        boolean locked = c.getTries() >= MAX_TRIES;
        if (right || locked) c.setCode(null);
        codes.save(c);
        if (!right) throw bad(locked ? "Too many wrong tries. Tap Send again for a new code." : "That code is not correct. Check the email and try again.");
    }

    /** These rows hold emails of people who may never sign up. */
    @Scheduled(cron = "0 30 * * * *")
    public void sweep() {
        codes.deleteOlderThan(ManilaTime.now().minusDays(1));
    }
}
