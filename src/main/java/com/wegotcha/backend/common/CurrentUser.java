package com.wegotcha.backend.common;

import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class CurrentUser {
    private final UserRepository userRepository;

    /** The authenticated user, or null when the request is anonymous. */
    public User getOrNull() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || a.getName() == null) return null;
        return userRepository.findByEmail(a.getName()).orElse(null);
    }

    public User get() {
        User u = getOrNull();
        if (u == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return u;
    }

    /** Earning (gigs, deliveries, listings) needs an ID approved by an admin. */
    public static void requireIdVerified(User user) {
        if (user.getIdVerifiedAt() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verify your ID to start earning. Open Profile, then Verify your ID.");
        }
    }

    /** An admin switched the account off. They cannot log in, so nothing of theirs may be found, booked or hired. */
    public static boolean suspended(User user) {
        return Boolean.FALSE.equals(user.getEnabled());
    }

    public static boolean paused(User user) {
        return user.getPausedUntil() != null && user.getPausedUntil().isAfter(ManilaTime.now());
    }

    /** Only where something new starts: a paused user can still finish what they already have. */
    public static void requireNotPaused(User user) {
        if (!paused(user)) return;
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Your account is paused until "
            + user.getPausedUntil().format(java.time.format.DateTimeFormatter.ofPattern("MMM d, h:mm a", java.util.Locale.ENGLISH))
            + " because of confirmed no-shows. You can still finish what you already have.");
    }

    public User requireNonAdmin() {
        User user = get();
        if (user.getRole() == Role.ADMIN) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN,
                "Admin accounts can only use the Admin portal");
        }
        return user;
    }
}