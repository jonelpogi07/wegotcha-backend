package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.PhoneCodeRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PhoneCheckServiceTest {
    private final PhoneCodeRepository codes = mock(PhoneCodeRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final PhoneCheckService service = new PhoneCheckService(codes, users, notifications, currentUser);
    private final User juan = User.builder().id(1L).firstName("Juan").lastName("Cruz").phone("09170000001").build();
    private final User admin = User.builder().id(99L).role(Role.ADMIN).build();

    @BeforeEach
    void setUp() {
        when(currentUser.requireNonAdmin()).thenReturn(juan);
        when(users.findByIdForUpdate(1L)).thenReturn(Optional.of(juan));
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin));
        when(codes.save(any())).thenAnswer(i -> i.getArgument(0));
        when(codes.findOpenForUpdate(1L)).thenReturn(Optional.empty());
    }

    private PhoneCode requested() {
        assertEquals("REQUESTED", service.request().status());
        ArgumentCaptor<PhoneCode> saved = ArgumentCaptor.forClass(PhoneCode.class);
        verify(codes).save(saved.capture());
        PhoneCode p = saved.getValue();
        p.setId(5L);
        when(codes.findById(5L)).thenReturn(Optional.of(p));
        when(codes.findOpenForUpdate(1L)).thenAnswer(i -> Optional.of(p).filter(x -> x.getCode() != null));
        return p;
    }

    private static void refused(int status, String part, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, e.getStatusCode().value());
        assertTrue(e.getReason().contains(part), e.getReason());
    }

    @Test
    void theCodeVerifiesTheNumberOnlyAfterItWasSent() {
        PhoneCode p = requested();
        String code = p.getCode();
        assertTrue(code.matches("\\d{6}"));
        verify(notifications).notify(eq(admin), eq(juan), any(), eq("Phone number to verify"), argThat(b -> !b.contains(code)), eq("/admin?tab=phones"), any());
        refused(409, "ended", () -> service.confirm(code));

        service.markSent(5L);
        verify(notifications).notify(eq(juan), isNull(), any(), eq("Your code was sent"), argThat(b -> !b.contains(code)), eq("/verify-phone"), any());
        assertEquals("VERIFIED", service.confirm(code.substring(0, 3) + " " + code.substring(3)).status());
        assertTrue(juan.getPhoneVerified());
        assertNull(p.getCode());
    }

    @Test
    void fiveWrongTriesEndTheCode() {
        PhoneCode p = requested();
        String code = p.getCode();
        service.markSent(5L);
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 4; i++) refused(400, "not correct", () -> service.confirm(wrong));
        refused(409, "Too many", () -> service.confirm(wrong));
        refused(409, "ended", () -> service.confirm(code));
        assertNotEquals(Boolean.TRUE, juan.getPhoneVerified());
    }

    @Test
    void aCodeEndsADayAfterItWasSent() {
        PhoneCode p = requested();
        p.setSentAt(ManilaTime.now().minusHours(25));
        refused(409, "ended", () -> service.confirm(p.getCode()));
    }

    @Test
    void askingTwiceKeepsTheSameCodeAndDoesNotAlertAgain() {
        PhoneCode p = requested();
        String code = p.getCode();
        assertEquals("REQUESTED", service.request().status());
        assertEquals(code, p.getCode());
        verify(notifications, times(1)).notify(eq(admin), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aNewCodeReplacesASentOneUpToThreeADay() {
        PhoneCode p = requested();
        service.markSent(5L);
        when(codes.countByUserIdAndCreatedAtAfter(eq(1L), any())).thenReturn(1L);
        service.request();
        assertNull(p.getCode());
        when(codes.countByUserIdAndCreatedAtAfter(eq(1L), any())).thenReturn(3L);
        refused(429, "tomorrow", service::request);
    }

    @Test
    void aVerifiedNumberNeedsNoCode() {
        juan.setPhoneVerified(true);
        refused(409, "already verified", service::request);
        assertEquals("VERIFIED", service.mine().status());
    }

    @Test
    void aSavedNumberIsStoredOneWayAndBelongsToOneAccount() {
        juan.setPhone(null);
        refused(400, "Add your mobile number", service::request);
        refused(400, "Add your mobile number", () -> PhoneCheckService.requirePhone(juan));
        assertEquals("09171234567", service.save("+639171234567").phone());
        assertEquals("09171234567", juan.getPhone());
        assertDoesNotThrow(() -> PhoneCheckService.requirePhone(juan));

        when(users.existsByPhone("09179999999")).thenReturn(true);
        refused(409, "already registered", () -> service.save("09179999999"));
        when(users.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("uq"));
        refused(409, "already registered", () -> service.save("09178888888")); // two people saving it at once
    }

    @Test
    void aNewNumberEndsTheCodeTextedToTheOldOne() {
        PhoneCode p = requested();
        String code = p.getCode();
        service.markSent(5L);
        service.save("09170000001");
        assertEquals(code, p.getCode()); // same number, same code
        service.save("09170000002");
        assertNull(p.getCode());
        refused(409, "ended", () -> service.confirm(code));
        assertNotEquals(Boolean.TRUE, juan.getPhoneVerified());
    }

    @Test
    void aVerifiedNumberIsLocked() {
        juan.setPhoneVerified(true);
        refused(409, "Contact support", () -> service.save("09170000002"));
        assertEquals("09170000001", juan.getPhone());
    }
}
