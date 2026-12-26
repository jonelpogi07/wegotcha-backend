package com.wegotcha.backend.service;

import com.wegotcha.backend.common.LegalConstants;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.GoogleLoginRequest;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/** Logs a person in with Google: into the account they already have, or a new one once they gave their name, age and consent. */
@Service
@RequiredArgsConstructor
public class GoogleLoginService {
    public enum Status { SIGNED_IN, NEW, CODE_NEEDED }
    public record Result(Status status, User user, GoogleTokens.Account google) {}

    private final UserRepository users;
    private final GoogleTokens tokens;
    private final EmailCodeService emailCodes;
    private final PasswordEncoder encoder;

    /** Not one transaction: a wrong code must stay counted, and a slow email must not hold a database connection. */
    public Result login(GoogleLoginRequest req) {
        GoogleTokens.Account g = tokens.verify(req.idToken());
        User known = users.findByGoogleSub(g.sub()).orElse(null);
        if (known != null) {
            checkAllowed(known);
            return new Result(Status.SIGNED_IN, known, g);
        }
        User u = users.findFirstByEmailIgnoreCase(g.email()).orElse(null);
        if (u != null) {
            checkAllowed(u);
            if (u.getGoogleSub() != null) throw refuse(HttpStatus.CONFLICT, "This account uses another Google account. Log in with your email and password.");
        } else {
            if (req.adult() == null) return new Result(Status.NEW, null, g);
            checkSignUp(req);
        }
        if (!g.emailTrusted()) {
            if (req.emailCode() == null || req.emailCode().isBlank()) {
                emailCodes.sendForGoogle(g.email());
                return new Result(Status.CODE_NEEDED, null, g);
            }
            emailCodes.consume(g.email(), req.emailCode());
        }
        if (u == null) {
            u = User.builder().email(g.email()).password(encoder.encode(UUID.randomUUID().toString())).hasPassword(false)
                .firstName(req.firstName().trim()).lastName(req.lastName().trim())
                .acceptedTermsVersion(req.acceptedTermsVersion()).acceptedTermsAt(ManilaTime.now())
                .gigCoins(0).build(); // free GigCoins come with the approved ID
        }
        u.setGoogleSub(g.sub());
        try {
            return new Result(Status.SIGNED_IN, users.save(u), g);
        } catch (DataIntegrityViolationException e) { // two taps at once: the other one saved first
            throw refuse(HttpStatus.CONFLICT, "This was already sent. Tap Continue with Google again.");
        }
    }

    /** An admin account must not open just because someone got into the admin's Google account. */
    private static void checkAllowed(User u) {
        if (Boolean.FALSE.equals(u.getEnabled())) throw refuse(HttpStatus.FORBIDDEN, "This account is not active");
        if (u.getRole() == Role.ADMIN) throw refuse(HttpStatus.FORBIDDEN, "Admins log in with their email and password.");
    }

    private static void checkSignUp(GoogleLoginRequest req) {
        LegalConstants.requireAccepted(req.acceptedTermsVersion());
        if (!Boolean.TRUE.equals(req.adult())) throw refuse(HttpStatus.BAD_REQUEST, "Confirm that you are 18 or older.");
        if (req.firstName() == null || req.firstName().isBlank() || req.lastName() == null || req.lastName().isBlank())
            throw refuse(HttpStatus.BAD_REQUEST, "Enter your first and last name.");
    }

    private static ResponseStatusException refuse(HttpStatus status, String message) { return new ResponseStatusException(status, message); }
}
