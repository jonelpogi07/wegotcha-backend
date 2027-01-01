package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.DevicePushToken;
import com.wegotcha.backend.domain.NotificationMute;
import com.wegotcha.backend.domain.PushCategory;
import com.wegotcha.backend.domain.PushSubscription;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.DevicePushTokenRepository;
import com.wegotcha.backend.repository.NotificationMuteRepository;
import com.wegotcha.backend.repository.PushSubscriptionRepository;
import com.wegotcha.backend.service.DeliveryProgressNotifier;
import com.wegotcha.backend.service.PushEndpointValidator;
import com.wegotcha.backend.service.PushService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/v1/push")
@RequiredArgsConstructor
public class PushController {
    private static final Pattern DEVICE_TOKEN = Pattern.compile("^Expo(nent)?PushToken\\[[A-Za-z0-9_-]{1,150}]$");

    private final PushService pushService;
    private final PushSubscriptionRepository repository;
    private final DevicePushTokenRepository deviceTokens;
    private final NotificationMuteRepository mutes;
    private final CurrentUser currentUser;
    private final DeliveryProgressNotifier progress;

    public record Keys(@NotBlank String p256dh, @NotBlank String auth) {}
    public record SubscribeRequest(@NotBlank @jakarta.validation.constraints.Size(max = 1000) String endpoint, @Valid @jakarta.validation.constraints.NotNull Keys keys, String lang) {}
    public record UnsubscribeRequest(@NotBlank String endpoint) {}
    public record RegisterDeviceRequest(@NotBlank String token, @NotBlank String platform, String lang, Boolean progress) {}
    public record UnregisterDeviceRequest(@NotBlank String token) {}
    public record MuteRequest(@NotNull Boolean muted) {}

    @GetMapping("/public-key")
    public Map<String, String> publicKey() {
        currentUser.get();
        return Map.of("publicKey", pushService.getPublicKey());
    }

    @PostMapping("/subscribe")
    public ResponseEntity<Void> subscribe(@Valid @RequestBody SubscribeRequest req) {
        User user = currentUser.get();
        if (!PushEndpointValidator.isValid(req.endpoint())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported push endpoint");
        }
        PushSubscription s = repository.findByEndpoint(req.endpoint()).orElseGet(PushSubscription::new);
        s.setUser(user);
        s.setEndpoint(req.endpoint());
        s.setP256dh(req.keys().p256dh());
        s.setAuth(req.keys().auth());
        s.setLang(lang(req.lang()));
        repository.save(s);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/subscribe")
    public ResponseEntity<Void> unsubscribe(@Valid @RequestBody UnsubscribeRequest req) {
        User user = currentUser.get();
        repository.findByEndpoint(req.endpoint())
                .filter(s -> s.getUser().getId().equals(user.getId()))
                .ifPresent(repository::delete);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/devices")
    public ResponseEntity<Void> registerDevice(@RequestBody RegisterDeviceRequest req) {
        User user = currentUser.requireNonAdmin();
        if (req.token() == null || !DEVICE_TOKEN.matcher(req.token()).matches()
                || !("android".equals(req.platform()) || "ios".equals(req.platform()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid device token or platform");
        }
        try {
            saveDevice(user, req);
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            saveDevice(user, req); // a second request registered the same phone first: update that row
        }
        return ResponseEntity.noContent().build();
    }

    private static String lang(String asked) {
        return "tl".equals(asked) ? "tl" : null;
    }

    private void saveDevice(User user, RegisterDeviceRequest req) {
        DevicePushToken t = deviceTokens.findByToken(req.token()).orElseGet(DevicePushToken::new);
        boolean bar = Boolean.TRUE.equals(req.progress());
        boolean showNow = bar && (!t.isProgress() || t.getUser() == null || !t.getUser().getId().equals(user.getId()));
        t.setProgress(bar);
        t.setUser(user);
        t.setToken(req.token());
        t.setPlatform(req.platform());
        t.setLang(lang(req.lang()));
        if (t.getCreatedAt() == null) t.setCreatedAt(ManilaTime.now());
        t.setLastSeenAt(ManilaTime.now());
        deviceTokens.save(t);
        if (showNow) progress.resend(user.getId());
    }

    @DeleteMapping("/devices")
    public ResponseEntity<Void> unregisterDevice(@RequestBody UnregisterDeviceRequest req) {
        User user = currentUser.requireNonAdmin();
        deviceTokens.findByToken(req.token())
                .filter(t -> t.getUser().getId().equals(user.getId()))
                .ifPresent(deviceTokens::delete);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/mutes")
    public Map<String, List<String>> mutes() {
        User user = currentUser.requireNonAdmin();
        return Map.of("muted", mutes.findByUserId(user.getId()).stream().map(NotificationMute::getCategory).toList());
    }

    @PutMapping("/mutes/{category}")
    public ResponseEntity<Void> setMute(@PathVariable String category, @RequestBody MuteRequest req) {
        User user = currentUser.requireNonAdmin();
        PushCategory c = PushCategory.fromId(category)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown category"));
        if (Boolean.TRUE.equals(req.muted())) {
            if (!mutes.existsByUserIdAndCategory(user.getId(), c.id())) {
                mutes.save(NotificationMute.builder().userId(user.getId()).category(c.id()).build());
            }
        } else {
            mutes.deleteByUserIdAndCategory(user.getId(), c.id());
        }
        return ResponseEntity.noContent().build();
    }
}
