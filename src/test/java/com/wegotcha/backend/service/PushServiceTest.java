package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.domain.DevicePushToken;
import com.wegotcha.backend.domain.Notification;
import com.wegotcha.backend.domain.PushSubscription;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.DevicePushTokenRepository;
import com.wegotcha.backend.repository.NotificationMuteRepository;
import com.wegotcha.backend.repository.NotificationRepository;
import com.wegotcha.backend.repository.PushSubscriptionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushServiceTest {
    private final PushSubscriptionRepository repo = mock(PushSubscriptionRepository.class);
    private final DevicePushTokenRepository devices = mock(DevicePushTokenRepository.class);
    private final NotificationMuteRepository mutes = mock(NotificationMuteRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final ExpoPushClient expo = mock(ExpoPushClient.class);
    private final ObjectMapper mapper = new ObjectMapper();

    private PushService service(String pub, String priv) {
        return new PushService(repo, mapper, devices, mutes, notifications, expo, pub, priv, "mailto:a@b.c");
    }

    private Notification notification() {
        return notification("GIG", null, "t", "b", "/x");
    }

    private Notification notification(String type, String eventKey, String title, String body, String link) {
        User u = new User();
        u.setId(7L);
        return Notification.builder().id(1L).user(u).type(type).eventKey(eventKey)
                .title(title).body(body).link(link).build();
    }

    private PushSubscription sub() {
        return PushSubscription.builder().id(3L).endpoint("https://fcm.googleapis.com/x").p256dh("k").auth("a").build();
    }

    private DevicePushToken device() {
        User u = new User();
        u.setId(7L);
        return DevicePushToken.builder().id(5L).user(u).token("ExponentPushToken[dev1]").platform("android").build();
    }

    @SuppressWarnings("unchecked")
    private List<ExpoPushClient.ExpoMessage> captureExpoMessages() {
        ArgumentCaptor<List<ExpoPushClient.ExpoMessage>> captor = ArgumentCaptor.forClass(List.class);
        verify(expo).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void disabledWithoutKeysSendsNothing() {
        PushService s = service("", "");
        assertFalse(s.isEnabled());
        assertEquals("", s.getPublicKey());
        s.sendTo(notification());
        verifyNoInteractions(repo);
    }

    @Test
    void malformedKeysAreNotAdvertised() {
        PushService s = service("pub", "priv");
        s.init();
        assertFalse(s.isEnabled());
        assertEquals("", s.getPublicKey());
    }

    @Test
    void goneSubscriptionIsDeleted() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(410).when(s).send(any(), any());
        s.sendTo(notification());
        verify(repo).deleteByEndpoint("https://fcm.googleapis.com/x");
    }

    @Test
    void chatPushSharesTheSendPathWithChatPayload() throws Exception {
        PushService s = spy(service("pub", "priv"));
        User u = new User();
        u.setId(7L);
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(201).when(s).send(any(), any());
        s.sendChat(u, "Ali", "hi", "/messages/40", "chat-40");
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(s, times(1)).send(any(), payload.capture());
        assertEquals(java.util.Map.of("title", "Ali", "body", "hi", "link", "/messages/40",
                "tag", "chat-40", "kind", "chat"), mapper.readValue(payload.getValue(), java.util.Map.class));
        verify(repo, never()).deleteByEndpoint(any());
    }

    @Test
    void everyDeviceGetsItsOwnLanguage() {
        DevicePushToken tagalog = device();
        tagalog.setLang("tl");
        when(devices.findByUserId(7L)).thenReturn(List.of(device(), tagalog));
        service("", "").sendTo(notification("GIG", null, "New offer", "\"Garden\" was cancelled.", "/x"));
        List<ExpoPushClient.ExpoMessage> sent = captureExpoMessages();
        assertEquals(List.of("New offer", "Bagong alok"), sent.stream().map(ExpoPushClient.ExpoMessage::title).toList());
        assertEquals("Kinansela ang \"Garden\".", sent.get(1).body());
    }

    private DevicePushToken withBar() {
        DevicePushToken d = device();
        d.setToken("ExponentPushToken[bar]");
        d.setProgress(true);
        return d;
    }

    /** The bar already shows these steps, so that phone stays quiet; older apps keep every alert. */
    @Test
    void aStepTheBarShowsMakesNoSoundOnThatPhone() {
        when(devices.findByUserId(7L)).thenReturn(List.of(device(), withBar()));
        service("", "").sendTo(notification("ORDER", "order-picked-up:5", "Order on the way", "b", "/orders/5"));
        assertEquals(List.of("ExponentPushToken[dev1]"), captureExpoMessages().stream().map(ExpoPushClient.ExpoMessage::to).toList());
    }

    @Test
    void aStepThatNeedsThePersonStillReachesEveryPhone() {
        when(devices.findByUserId(7L)).thenReturn(List.of(device(), withBar()));
        service("", "").sendTo(notification("ORDER", "order-waiting:5", "Your rider is here", "b", "/orders/5"));
        assertEquals(2, captureExpoMessages().size());
    }

    @Test
    void progressGoesOnlyToPhonesWithTheBarAndHasNoTextOfItsOwn() throws Exception {
        when(devices.findByUserId(7L)).thenReturn(List.of(device(), withBar()));
        service("", "").sendProgress(7L, lang -> Map.of("kind", "delivery-progress", "state", "on"));
        List<ExpoPushClient.ExpoMessage> sent = captureExpoMessages();
        assertEquals(1, sent.size());
        assertEquals(Map.of("to", "ExponentPushToken[bar]", "priority", "high", "data", Map.of("kind", "delivery-progress", "state", "on")),
                mapper.readValue(mapper.writeValueAsString(sent.get(0)), Map.class));
    }

    @Test
    void mutedOrdersShowNoBarButStillRemoveOne() {
        when(mutes.existsByUserIdAndCategory(7L, "orders")).thenReturn(true);
        when(devices.findByUserId(7L)).thenReturn(List.of(withBar()));
        service("", "").sendProgress(7L, lang -> Map.of("state", "on"));
        verifyNoInteractions(expo);
        service("", "").sendProgress(7L, lang -> Map.of("state", "end"));
        assertEquals(1, captureExpoMessages().size());
    }

    @Test
    void topUpWordsNeverReachTheAppInTagalogEither() {
        DevicePushToken tagalog = device();
        tagalog.setLang("tl");
        when(devices.findByUserId(7L)).thenReturn(List.of(tagalog));
        service("", "").sendTo(notification("WALLET", "low-balance:1", "Low GigCoin balance",
                "A client tried to hire you but your GigCoins are not enough to pay the system fee charged on completion. Top up to keep receiving gigs.", "/top-up"));
        ExpoPushClient.ExpoMessage m = captureExpoMessages().get(0);
        assertEquals("Kulang ang GigCoins", m.title());
        assertEquals("May client na gustong kumuha sa iyo pero kulang ang GigCoins mo para sa system fee na kinukuha kapag natapos na.", m.body());
    }

    @Test
    void whatAPersonWroteIsNeverTranslated() {
        User u = new User();
        u.setId(7L);
        DevicePushToken tagalog = device();
        tagalog.setLang("tl");
        when(devices.findByUserId(7L)).thenReturn(List.of(tagalog));
        service("", "").sendChat(u, "New message", "New offer", "/messages/1", "chat-1");
        ExpoPushClient.ExpoMessage m = captureExpoMessages().get(0);
        assertEquals("Bagong mensahe", m.title());
        assertEquals("New offer", m.body());
    }

    @Test
    void sendFailureIsSwallowed() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doThrow(new IOException("boom")).when(s).send(any(), any());
        assertDoesNotThrow(() -> s.sendTo(notification()));
        verify(repo, never()).deleteByEndpoint(any());
    }

    @Test
    void mutedCategorySendsNothing() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(mutes.existsByUserIdAndCategory(7L, "wallet")).thenReturn(true);

        s.sendTo(notification("WALLET", null, "t", "b", "/top-up"));

        verify(s, never()).send(any(), any());
        verifyNoInteractions(expo);
        verifyNoInteractions(devices);
        verify(repo, never()).findByUserId(any());
    }

    @Test
    void nativeSentWithoutVapidKeys() throws Exception {
        PushService s = service("", "");
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(notifications.countByUserIdAndReadAtIsNull(7L)).thenReturn(3L);
        when(expo.send(anyList())).thenReturn(List.of("ok"));

        s.sendTo(notification("APPLICATION", null, "t", "b", "/x"));

        verify(repo, never()).findByUserId(any());
        ExpoPushClient.ExpoMessage m = captureExpoMessages().get(0);
        assertEquals("ExponentPushToken[dev1]", m.to());
        assertEquals("t", m.title());
        assertEquals("b", m.body());
        assertEquals("my-gigs", m.channelId());
        assertEquals(Map.of("link", "/x"), m.data());
        assertEquals(3, m.badge());
        assertEquals("high", m.priority());
        assertNull(m.categoryId());
    }

    @Test
    void expoFailureStillSendsWebPush() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(201).when(s).send(any(), any());
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(expo.send(anyList())).thenThrow(new RuntimeException("expo down"));

        assertDoesNotThrow(() -> s.sendTo(notification()));

        verify(s).send(any(), any());
    }

    @Test
    void deviceNotRegisteredTokenDeleted() {
        PushService s = service("", "");
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(expo.send(anyList())).thenReturn(List.of("DeviceNotRegistered"));

        s.sendTo(notification());

        verify(devices).deleteByToken("ExponentPushToken[dev1]");
    }

    @Test
    void lowBalanceUsesNeutralTextForExpoOnly() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(201).when(s).send(any(), any());
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(expo.send(anyList())).thenReturn(List.of("ok"));
        String originalBody = "New order but your GigCoin balance is too low to cover the fee. Top up to keep receiving orders.";
        Notification n = notification("WALLET", "low-balance:1", "Top up to accept orders", originalBody, "/top-up");

        s.sendTo(n);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(s).send(any(), payload.capture());
        Map<?, ?> web = mapper.readValue(payload.getValue(), Map.class);
        assertEquals("Top up to accept orders", web.get("title"));
        assertEquals(originalBody, web.get("body"));

        ExpoPushClient.ExpoMessage m = captureExpoMessages().get(0);
        assertEquals("Low GigCoin balance", m.title());
        assertEquals("New order but your GigCoin balance is too low to cover the fee.", m.body());
        assertEquals("wallet", m.channelId());
    }

    @Test
    void chatUsesChatChannelAndTag() throws Exception {
        PushService s = spy(service("pub", "priv"));
        User u = new User();
        u.setId(7L);
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(201).when(s).send(any(), any());
        when(devices.findByUserId(7L)).thenReturn(List.of(device()));
        when(notifications.countByUserIdAndReadAtIsNull(7L)).thenReturn(2L);
        when(expo.send(anyList())).thenReturn(List.of("ok"));

        s.sendChat(u, "Ali", "hi", "/messages/40", "chat-40");

        ExpoPushClient.ExpoMessage m = captureExpoMessages().get(0);
        assertEquals("chat", m.channelId());
        assertEquals("Ali", m.title());
        assertEquals("hi", m.body());
        assertEquals(Map.of("link", "/messages/40", "tag", "chat-40"), m.data());
        assertEquals("high", m.priority());
        assertEquals(2, m.badge());
        assertEquals("chat", m.categoryId());
    }

    @Test
    void subscriptionMadeWithAnOldKeyIsDeleted() throws Exception {
        PushService s = spy(service("pub", "priv"));
        when(repo.findByUserId(7L)).thenReturn(List.of(sub()));
        doReturn(403).when(s).send(any(), any());
        s.sendTo(notification());
        verify(repo).deleteByEndpoint("https://fcm.googleapis.com/x");
    }
}
