package com.wegotcha.backend.service;

import com.wegotcha.backend.common.EasyPasswords;
import com.wegotcha.backend.common.LoginThrottle;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.util.Objects;

import static org.springframework.http.HttpStatus.*;

/** Password resets (by an admin or an emailed code) and a signed-in user's own change. All sign every existing device out. */
@Service
@RequiredArgsConstructor
public class PasswordService {
    // No 0/O or 1/l/I: the admin reads this out to the user.
    private static final String LETTERS = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final LoginThrottle throttle;
    private final AdminAuditService audit;
    private final EmailCodeService emailCodes;

    /** Returns the temporary password. It is never stored or logged in plain text, so it can be shown only once. */
    @Transactional
    public String resetByAdmin(Long userId) {
        User u = users.findById(userId).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "User not found"));
        if (u.getRole() == Role.ADMIN) throw new ResponseStatusException(FORBIDDEN, "An admin's password can't be reset here");
        if (Boolean.FALSE.equals(u.getEnabled())) throw new ResponseStatusException(CONFLICT, "This account is not active");
        StringBuilder temp = new StringBuilder();
        for (int i = 0; i < 12; i++) temp.append(LETTERS.charAt(RANDOM.nextInt(LETTERS.length())));
        set(u, temp.toString());
        throttle.clear(u.getEmail());
        audit.record("RESET_PASSWORD", "USER", userId, "Temporary password issued");
        return temp.toString();
    }

    /** Not one transaction: a wrong code must stay counted even though this refuses. */
    public User resetByCode(String email, String code, String next) {
        EasyPasswords.require(next, email); // not the name: that would let a stranger test it against the account
        emailCodes.consume(email, code);
        User u = users.findFirstByEmailIgnoreCase(email.trim()).filter(EmailCodeService::canReset)
            .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "This code has ended. Tap Send again for a new one."));
        set(u, next);
        throttle.clear(u.getEmail());
        return u;
    }

    @Transactional
    public User change(User u, String current, String next) {
        throttle.checkAllowed(u.getEmail());
        if (!encoder.matches(current, u.getPassword())) {
            throttle.recordFailure(u.getEmail());
            throw new ResponseStatusException(BAD_REQUEST, "Your current password is not correct");
        }
        throttle.clear(u.getEmail());
        // A missing name becomes "" so it is not read as the word "null".
        String first = Objects.toString(u.getFirstName(), ""), last = Objects.toString(u.getLastName(), "");
        EasyPasswords.require(next, first, last, first + " " + last, u.getEmail());
        set(u, next);
        return u;
    }

    private void set(User u, String password) {
        u.setPassword(encoder.encode(password));
        u.setHasPassword(true);
        u.setPasswordChangedAt(ManilaTime.now());
        u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        users.save(u);
    }
}
