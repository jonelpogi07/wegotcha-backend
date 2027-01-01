package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.DevicePushToken;
import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.PushCategory;
import com.wegotcha.backend.domain.PushSubscription;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.DevicePushTokenRepository;
import com.wegotcha.backend.repository.NotificationMuteRepository;
import com.wegotcha.backend.repository.NotificationRepository;
import com.wegotcha.backend.repository.PushSubscriptionRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.Security;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

@Slf4j
@Service
public class PushService {
    static final String NEW_MESSAGE = "New message";
    private static final Pattern TOP_UP_SENTENCE = Pattern.compile("\\s*Top up to keep receiving [^.]+\\.");

    private final PushSubscriptionRepository repository;
    private final ObjectMapper mapper;
    private final DevicePushTokenRepository deviceTokens;
    private final NotificationMuteRepository mutes;
    private final NotificationRepository notifications;
    private final ExpoPushClient expo;
    private final String publicKey;
    private final String privateKey;
    private final String subject;
    private nl.martijndwars.webpush.PushService client;

    public PushService(PushSubscriptionRepository repository, ObjectMapper mapper,
                       DevicePushTokenRepository deviceTokens, NotificationMuteRepository mutes,
                       NotificationRepository notifications, ExpoPushClient expo,
                       @Value("${push.vapid.public:}") String publicKey,
                       @Value("${push.vapid.private:}") String privateKey,
                       @Value("${push.vapid.subject:}") String subject) {
        this.repository = repository;
        this.mapper = mapper;
        this.deviceTokens = deviceTokens;
        this.mutes = mutes;
        this.notifications = notifications;
        this.expo = expo;
        this.publicKey = publicKey;
        this.privateKey = privateKey;
        this.subject = subject;
    }

    @PostConstruct
    void init() {
        if (!hasKeys()) return;
        try {
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(new BouncyCastleProvider());
            }
            client = new nl.martijndwars.webpush.PushService(publicKey, privateKey, subject);
        } catch (Exception e) {
            log.warn("Web push disabled: invalid VAPID configuration", e);
            client = null;
        }
    }

    public boolean isEnabled() {
        return hasKeys() && client != null;
    }

    private boolean hasKeys() {
        return publicKey != null && !publicKey.isBlank() && privateKey != null && !privateKey.isBlank();
    }

    public String getPublicKey() {
        return isEnabled() ? publicKey : "";
    }

    /** Pushes to every subscription and device of the notification's user; never throws. */
    public void sendTo(Notification n) {
        User user = n.getUser();
        PushCategory category = PushCategory.forType(n.getType());
        if (isMuted(user, category)) return;
        push(user, lang -> Map.of(
                "title", in(lang, nz(n.getTitle())),
                "body", in(lang, nz(n.getBody())),
                "link", nz(n.getLink())), "notification " + n.getId());
        boolean lowBalance = n.getEventKey() != null && n.getEventKey().startsWith("low-balance:");
        String title = lowBalance ? "Low GigCoin balance" : nz(n.getTitle());
        String body = lowBalance ? neutralBody(n.getBody()) : nz(n.getBody());
        sendNative(user, category, lang -> in(lang, title), lang -> in(lang, body), Map.of("link", nz(n.getLink())), "notification " + n.getId(),
                DeliveryProgress.quiet(n.getEventKey(), n.getLink()));
    }

    /** Pushes a chat message to every subscription and device of the recipient; no notifications row. Never throws. */
    public void sendChat(User recipient, String title, String body, String link, String tag) {
        if (isMuted(recipient, PushCategory.CHAT)) return;
        // Only our own fallback title is translated, never what a person wrote.
        UnaryOperator<String> heading = lang -> NEW_MESSAGE.equals(title) ? in(lang, title) : nz(title);
        push(recipient, lang -> Map.of(
                "title", heading.apply(lang),
                "body", nz(body),
                "link", nz(link),
                "tag", nz(tag),
                "kind", "chat"), "chat " + tag);
        sendNative(recipient, PushCategory.CHAT, heading, lang -> nz(body),
                Map.of("link", nz(link), "tag", nz(tag)), "chat " + tag, false);
    }

    private static String in(String lang, String text) {
        return "tl".equals(lang) ? NotificationTl.tl(text) : text;
    }

    private boolean isMuted(User user, PushCategory category) {
        return user != null && user.getId() != null
                && mutes.existsByUserIdAndCategory(user.getId(), category.id());
    }

    private void push(User user, Function<String, Map<String, String>> fields, String what) {
        if (!hasKeys()) return; // web push no-ops without a VAPID client; native push still goes out below
        try {
            for (PushSubscription s : repository.findByUserId(user.getId())) {
                if (!PushEndpointValidator.isValid(s.getEndpoint())) {
                    log.warn("Skipping push to subscription {}: endpoint not allowed", s.getId());
                    continue;
                }
                try {
                    int status = send(s, mapper.writeValueAsString(fields.apply(s.getLang())));
                    // 403: made with an older VAPID key, so it can never work; the website subscribes again by itself.
                    if (status == 403 || status == 404 || status == 410) repository.deleteByEndpoint(s.getEndpoint());
                    else if (status >= 400) log.warn("Push to subscription {} failed with HTTP {}", s.getId(), status);
                } catch (Exception e) {
                    log.warn("Push to subscription {} failed: {}", s.getId(), e.toString());
                }
            }
        } catch (Exception e) {
            log.warn("Push for {} failed: {}", what, e.toString());
        }
    }

    private void sendNative(User user, PushCategory category, UnaryOperator<String> title, UnaryOperator<String> body,
                            Map<String, String> data, String what, boolean onTheBar) {
        try {
            if (user == null || user.getId() == null) return;
            List<DevicePushToken> tokens = deviceTokens.findByUserId(user.getId());
            if (tokens == null || tokens.isEmpty()) return;
            int badge = (int) notifications.countByUserIdAndReadAtIsNull(user.getId());
            String priority = (category == PushCategory.NEARBY_GIGS || category == PushCategory.ACCOUNT)
                    ? "default" : "high";
            List<ExpoPushClient.ExpoMessage> messages = new ArrayList<>();
            for (DevicePushToken t : tokens) {
                if (onTheBar && t.isProgress()) continue; // that phone already shows it
                messages.add(new ExpoPushClient.ExpoMessage(
                        t.getToken(), title.apply(t.getLang()), body.apply(t.getLang()), category.id(), data, badge, priority,
                        category == PushCategory.CHAT ? "chat" : null));
            }
            deliver(messages);
        } catch (Exception e) {
            log.warn("Native push for {} failed: {}", what, e.toString());
        }
    }

    /** Moves the delivery progress bar. No title or body: Android hands such a message to the app, which draws the bar. Never throws. */
    public void sendProgress(Long userId, Function<String, Map<String, String>> fields) {
        try {
            List<DevicePushToken> phones = deviceTokens.findByUserId(userId).stream().filter(DevicePushToken::isProgress).toList();
            if (phones.isEmpty()) return;
            boolean muted = mutes.existsByUserIdAndCategory(userId, PushCategory.ORDERS.id());
            List<ExpoPushClient.ExpoMessage> messages = new ArrayList<>();
            for (DevicePushToken t : phones) {
                Map<String, String> data = fields.apply(t.getLang());
                if (muted && !"end".equals(data.get("state"))) continue;
                messages.add(new ExpoPushClient.ExpoMessage(t.getToken(), null, null, null, data, null, "high", null));
            }
            if (!messages.isEmpty()) deliver(messages);
        } catch (Exception e) {
            log.warn("Progress push for user {} failed: {}", userId, e.toString());
        }
    }

    private void deliver(List<ExpoPushClient.ExpoMessage> messages) {
        // shortcut: Expo push tickets only, no receipt polling; add receipts if delivery errors need tracking.
        List<String> results = expo.send(messages);
        if (results == null) return;
        for (int i = 0; i < messages.size() && i < results.size(); i++) {
            if ("DeviceNotRegistered".equals(results.get(i))) {
                deviceTokens.deleteByToken(messages.get(i).to());
            }
        }
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }

    /** Drops the top-up sentence for the neutral low-balance wording used by the app. */
    static String neutralBody(String body) {
        if (body == null) return "";
        return TOP_UP_SENTENCE.matcher(body).replaceAll("").strip();
    }

    /** Performs the HTTP call; returns the push service's status code. */
    int send(PushSubscription s, String payload) throws Exception {
        if (client == null) return 0;
        var req = new nl.martijndwars.webpush.Notification(s.getEndpoint(), s.getP256dh(), s.getAuth(), payload);
        // The library prepares the encrypted, VAPID-signed request; we send it with the JDK client because the
        // library's bundled async client sends no SNI and fails TLS against fcm.googleapis.com on Java 17.
        var post = client.preparePost(req, nl.martijndwars.webpush.Encoding.AES128GCM);
        var builder = java.net.http.HttpRequest.newBuilder(java.net.URI.create(s.getEndpoint()))
                .timeout(java.time.Duration.ofSeconds(10))
                .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(
                        post.getEntity().getContent().readAllBytes()));
        for (var h : post.getAllHeaders()) {
            String name = h.getName();
            if (name.equalsIgnoreCase("Content-Length") || name.equalsIgnoreCase("Host")
                    || name.equalsIgnoreCase("Connection")) continue;
            builder.header(name, h.getValue());
        }
        return HTTP.send(builder.build(), java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(10)).build();
}
