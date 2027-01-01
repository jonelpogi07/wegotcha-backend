package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.DevicePushToken;
import com.wegotcha.backend.domain.NotificationMute;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.DevicePushTokenRepository;
import com.wegotcha.backend.repository.NotificationMuteRepository;
import com.wegotcha.backend.repository.PushSubscriptionRepository;
import com.wegotcha.backend.service.PushService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushDeviceControllerTest {
    private final PushService pushService = mock(PushService.class);
    private final PushSubscriptionRepository subscriptions = mock(PushSubscriptionRepository.class);
    private final DevicePushTokenRepository tokens = mock(DevicePushTokenRepository.class);
    private final NotificationMuteRepository mutes = mock(NotificationMuteRepository.class);
    private final com.wegotcha.backend.service.DeliveryProgressNotifier progress = mock(com.wegotcha.backend.service.DeliveryProgressNotifier.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final PushController controller = new PushController(pushService, subscriptions, tokens, mutes, currentUser, progress);

    private static final String VALID_TOKEN = "ExponentPushToken[abcDEF123_-]";

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(7L).build());
    }

    @Test
    void registerCreatesToken() {
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.empty());

        var res = controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", null));

        assertEquals(204, res.getStatusCode().value());
        ArgumentCaptor<DevicePushToken> saved = ArgumentCaptor.forClass(DevicePushToken.class);
        verify(tokens).save(saved.capture());
        assertEquals(VALID_TOKEN, saved.getValue().getToken());
        assertEquals("android", saved.getValue().getPlatform());
        assertEquals("tl", saved.getValue().getLang());
        assertEquals(7L, saved.getValue().getUser().getId());
        assertNotNull(saved.getValue().getCreatedAt());
        assertNotNull(saved.getValue().getLastSeenAt());
    }

    @Test
    void registerReassignsTokenToNewUser() {
        DevicePushToken existing = DevicePushToken.builder()
                .id(1L).user(User.builder().id(1L).build()).token(VALID_TOKEN).platform("android").build();
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.of(existing));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(2L).build());

        controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", null));

        ArgumentCaptor<DevicePushToken> saved = ArgumentCaptor.forClass(DevicePushToken.class);
        verify(tokens).save(saved.capture());
        assertEquals(2L, saved.getValue().getUser().getId());
        assertEquals(VALID_TOKEN, saved.getValue().getToken());
        assertNotNull(saved.getValue().getLastSeenAt());
    }

    /** Only the app with the bar asks for it; an order already on its way shows at once, but not again on every start. */
    @Test
    void aPhoneWithTheBarGetsItsRunningOrdersOnce() {
        DevicePushToken existing = DevicePushToken.builder().id(1L).user(User.builder().id(7L).build()).token(VALID_TOKEN).platform("android").build();
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.of(existing));

        controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", null));
        assertFalse(existing.isProgress());
        verify(progress, never()).resend(any());

        controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", true));
        controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", true));
        assertTrue(existing.isProgress());
        verify(progress, times(1)).resend(7L);

        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(2L).build());
        controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", true));
        verify(progress).resend(2L);
    }

    @Test
    void registerRejectsMalformedToken() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> controller.registerDevice(new PushController.RegisterDeviceRequest("abc", "android", null, null)));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        ResponseStatusException p = assertThrows(ResponseStatusException.class,
                () -> controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "windows", null, null)));
        assertEquals(HttpStatus.BAD_REQUEST, p.getStatusCode());
        verify(tokens, never()).save(any());
    }

    @Test
    void unregisterIgnoresOtherUsersToken() {
        DevicePushToken other = DevicePushToken.builder()
                .id(1L).user(User.builder().id(2L).build()).token(VALID_TOKEN).platform("android").build();
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.of(other));

        var res = controller.unregisterDevice(new PushController.UnregisterDeviceRequest(VALID_TOKEN));

        assertEquals(204, res.getStatusCode().value());
        verify(tokens, never()).delete(any());
        verify(tokens, never()).deleteByToken(any());
    }

    @Test
    void unregisterDeletesOwnToken() {
        DevicePushToken mine = DevicePushToken.builder()
                .id(1L).user(User.builder().id(7L).build()).token(VALID_TOKEN).platform("android").build();
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.of(mine));

        var res = controller.unregisterDevice(new PushController.UnregisterDeviceRequest(VALID_TOKEN));

        assertEquals(204, res.getStatusCode().value());
        verify(tokens).delete(mine);
    }

    @Test
    void muteAndUnmuteCategory() {
        when(mutes.existsByUserIdAndCategory(7L, "nearby-gigs")).thenReturn(false);

        var res = controller.setMute("nearby-gigs", new PushController.MuteRequest(true));
        assertEquals(204, res.getStatusCode().value());
        ArgumentCaptor<NotificationMute> saved = ArgumentCaptor.forClass(NotificationMute.class);
        verify(mutes).save(saved.capture());
        assertEquals(7L, saved.getValue().getUserId());
        assertEquals("nearby-gigs", saved.getValue().getCategory());

        var unmute = controller.setMute("nearby-gigs", new PushController.MuteRequest(false));
        assertEquals(204, unmute.getStatusCode().value());
        verify(mutes).deleteByUserIdAndCategory(7L, "nearby-gigs");

        // idempotent mute: already muted does not insert again
        when(mutes.existsByUserIdAndCategory(7L, "wallet")).thenReturn(true);
        controller.setMute("wallet", new PushController.MuteRequest(true));
        verify(mutes, never()).save(org.mockito.ArgumentMatchers.argThat(m -> "wallet".equals(m.getCategory())));
    }

    @Test
    void listsMutesForCurrentUser() {
        when(mutes.findByUserId(7L)).thenReturn(List.of(
                NotificationMute.builder().userId(7L).category("wallet").build(),
                NotificationMute.builder().userId(7L).category("nearby-gigs").build()));

        Map<String, List<String>> result = controller.mutes();

        assertEquals(Map.of("muted", List.of("wallet", "nearby-gigs")), result);
    }

    @Test
    void muteRejectsUnknownCategory() {
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> controller.setMute("x", new PushController.MuteRequest(true)));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(mutes, never()).save(any());
    }

    @Test
    void adminIsRejected() {
        when(currentUser.requireNonAdmin()).thenThrow(
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin accounts can only use the Admin portal"));

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", null)));
        assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        assertThrows(ResponseStatusException.class, () -> controller.mutes());
        verifyNoInteractions(tokens, mutes);
    }

    @Test
    void adminCanTurnOnWebsiteAlerts() {
        User admin = User.builder().id(7L).role(Role.ADMIN).build();
        when(currentUser.get()).thenReturn(admin);
        when(currentUser.requireNonAdmin()).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "no"));

        when(pushService.getPublicKey()).thenReturn("key");
        assertEquals("key", assertDoesNotThrow(controller::publicKey).get("publicKey"));
        // Past the sign-in check, a made-up address is refused as such.
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> controller.subscribe(
                new PushController.SubscribeRequest("https://example.test/x", new PushController.Keys("a", "b"), null)));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        assertEquals(204, controller.unsubscribe(new PushController.UnsubscribeRequest("https://example.test/x")).getStatusCode().value());
    }

    @Test
    void twoRegistrationsAtOnceBothSucceed() {
        DevicePushToken winner = DevicePushToken.builder().id(1L).user(User.builder().id(1L).build()).token(VALID_TOKEN).build();
        when(tokens.findByToken(VALID_TOKEN)).thenReturn(Optional.empty(), Optional.of(winner));
        when(tokens.save(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate"))
            .thenAnswer(i -> i.getArgument(0));

        var res = controller.registerDevice(new PushController.RegisterDeviceRequest(VALID_TOKEN, "android", "tl", null));

        assertEquals(204, res.getStatusCode().value());
        assertEquals(7L, winner.getUser().getId());
        verify(tokens).save(winner);
    }
}
