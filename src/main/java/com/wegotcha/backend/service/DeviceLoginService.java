package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.DeviceLogin;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.DeviceLoginDTO;
import com.wegotcha.backend.repository.DeviceLoginRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

/** Fingerprint login: the phone unlocks a random key with the fingerprint and trades it for a normal session. */
@Service
@RequiredArgsConstructor
public class DeviceLoginService {
    static final int UNUSED_DAYS = 30;
    private static final String ENDED = "Fingerprint login has ended. Log in with your password, then turn it on again in Profile.";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final DeviceLoginRepository logins;
    private final UserRepository users;

    public DeviceLoginDTO enable(User u) {
        if (u.getRole() == Role.ADMIN) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin accounts log in with a password only");
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        DeviceLogin saved = logins.save(DeviceLogin.builder().userId(u.getId()).keyHash(hash(key))
            .tokenVersion(version(u)).lastUsedAt(ManilaTime.now()).build());
        return new DeviceLoginDTO(saved.getId(), key);
    }

    public User login(String key) {
        DeviceLogin d = logins.findByKeyHash(hash(key)).orElseThrow(DeviceLoginService::ended);
        if (d.getLastUsedAt().isBefore(oldestAllowed())) throw ended();
        User u = users.findById(d.getUserId()).orElseThrow(DeviceLoginService::ended);
        if (!Boolean.TRUE.equals(u.getEnabled())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "This account is not active");
        if (u.getRole() == Role.ADMIN || version(u) != d.getTokenVersion()) throw ended();
        d.setLastUsedAt(ManilaTime.now());
        logins.save(d);
        return u;
    }

    public void disable(User u, Long id) {
        logins.deleteOwn(id, u.getId());
    }

    @Scheduled(cron = "0 20 4 * * *", zone = "Asia/Manila")
    public void sweep() {
        logins.deleteUnused(oldestAllowed());
    }

    private static LocalDateTime oldestAllowed() {
        return ManilaTime.now().minusDays(UNUSED_DAYS);
    }

    private static int version(User u) {
        return u.getTokenVersion() == null ? 0 : u.getTokenVersion();
    }

    private static ResponseStatusException ended() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED, ENDED);
    }

    /** The key is 256 random bits, so a plain hash is enough. */
    static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
