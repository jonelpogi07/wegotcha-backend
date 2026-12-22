package com.wegotcha.backend.service;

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

import static org.springframework.http.HttpStatus.*;

/** Admin password resets and a signed-in user's own password change. Both sign every existing device out. */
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

    @Transactional
    public User change(User u, String current, String next) {
        throttle.checkAllowed(u.getEmail());
        if (!encoder.matches(current, u.getPassword())) {
            throttle.recordFailure(u.getEmail());
            throw new ResponseStatusException(BAD_REQUEST, "Your current password is not correct");
        }
        throttle.clear(u.getEmail());
        set(u, next);
        return u;
    }

    private void set(User u, String password) {
        u.setPassword(encoder.encode(password));
        u.setPasswordChangedAt(ManilaTime.now());
        u.setTokenVersion((u.getTokenVersion() == null ? 0 : u.getTokenVersion()) + 1);
        users.save(u);
    }
}
