package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.EmailCode;
import com.wegotcha.backend.repository.EmailCodeRepository;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailCodeServiceTest {
    private final EmailCodeRepository codes = mock(EmailCodeRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final EmailSender sender = mock(EmailSender.class);
    private final EmailCodeService service = new EmailCodeService(codes, users, sender, 280);

    @BeforeEach
    void setUp() {
        when(codes.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static int status(org.junit.jupiter.api.function.Executable e) {
        return assertThrows(ResponseStatusException.class, e).getStatusCode().value();
    }

    private EmailCode latest(String code, int minutesOld) {
        EmailCode c = EmailCode.builder().id(7L).email("ana@example.com").code(code).createdAt(ManilaTime.now().minusMinutes(minutesOld)).build();
        when(codes.findFirstByEmailOrderByIdDesc("ana@example.com")).thenReturn(Optional.of(c));
        when(codes.findLatestForUpdate("ana@example.com")).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void sendsASixDigitCodeAndSavesItUnderTheLowercaseEmail() {
        service.request(" Ana@Example.com ");
        ArgumentCaptor<EmailCode> saved = ArgumentCaptor.forClass(EmailCode.class);
        verify(codes).save(saved.capture());
        assertEquals("ana@example.com", saved.getValue().getEmail());
        assertTrue(saved.getValue().getCode().matches("\\d{6}"));
        verify(sender).sendCode("ana@example.com", saved.getValue().getCode());
    }

    @Test
    void aRegisteredEmailGetsNoCode() {
        when(users.existsByEmailIgnoreCase("ana@example.com")).thenReturn(true);
        assertEquals(409, status(() -> service.request("ana@example.com")));
        verifyNoInteractions(sender);
    }

    @Test
    void askingAgainWithinAMinuteDoesNotSendTwice() {
        latest("123456", 0);
        service.request("ana@example.com");
        verifyNoInteractions(sender);
        latest("123456", 2);
        service.request("ana@example.com");
        verify(sender).sendCode(eq("ana@example.com"), anyString());
    }

    @Test
    void aForgottenPasswordCodeGoesOnlyToAnActiveNormalAccount() {
        service.requestReset("nobody@example.com");
        com.wegotcha.backend.domain.User u = com.wegotcha.backend.domain.User.builder().id(5L).email("Ana@example.com").build();
        when(users.findFirstByEmailIgnoreCase("ana@example.com")).thenReturn(Optional.of(u));
        u.setEnabled(false);
        service.requestReset("ana@example.com");
        u.setEnabled(true);
        u.setRole(com.wegotcha.backend.domain.Role.ADMIN);
        service.requestReset("ana@example.com");
        verifyNoInteractions(sender);

        u.setRole(com.wegotcha.backend.domain.Role.USER);
        service.requestReset(" ANA@example.com ");
        verify(sender).sendCode(eq("ana@example.com"), anyString());
    }

    @Test
    void limitsCodesPerEmailAndForTheWholeApp() {
        when(codes.countByEmailAndCreatedAtAfter(eq("ana@example.com"), any())).thenReturn(5L);
        assertEquals(429, status(() -> service.request("ana@example.com")));
        when(codes.countByEmailAndCreatedAtAfter(eq("ana@example.com"), any())).thenReturn(0L);
        when(codes.countByCreatedAtAfter(any())).thenReturn(280L);
        assertEquals(429, status(() -> service.request("ana@example.com")));
        verifyNoInteractions(sender);
    }

    @Test
    void aFailedSendIsForgottenSoTheUserCanTryAgain() {
        doThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY, "x")).when(sender).sendCode(anyString(), anyString());
        assertEquals(502, status(() -> service.request("ana@example.com")));
        verify(codes).delete(any(EmailCode.class));
    }

    @Test
    void theRightCodeWorksOnce() {
        EmailCode c = latest("123456", 14);
        service.consume("Ana@example.com", " 123456 ");
        assertNull(c.getCode());
        assertEquals(400, status(() -> service.consume("ana@example.com", "123456")));
    }

    @Test
    void anOldOrMissingCodeIsRefused() {
        latest("123456", 16);
        assertEquals(400, status(() -> service.consume("ana@example.com", "123456")));
        assertEquals(400, status(() -> service.consume("someone@example.com", "123456")));
        assertEquals(400, status(() -> service.consume("ana@example.com", null)));
    }

    @Test
    void fiveWrongTriesEndTheCode() {
        EmailCode c = latest("123456", 1);
        for (int i = 0; i < 5; i++) assertEquals(400, status(() -> service.consume("ana@example.com", "000000")));
        assertNull(c.getCode());
        assertEquals(400, status(() -> service.consume("ana@example.com", "123456")));
    }
}
