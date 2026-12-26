package com.wegotcha.backend.service;

import com.wegotcha.backend.common.LegalConstants;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.GoogleLoginRequest;
import com.wegotcha.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static com.wegotcha.backend.service.GoogleLoginService.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GoogleLoginServiceTest {
    private static final String TERMS = LegalConstants.CURRENT_LEGAL_VERSION;
    private final UserRepository users = mock(UserRepository.class);
    private final GoogleTokens tokens = mock(GoogleTokens.class);
    private final EmailCodeService codes = mock(EmailCodeService.class);
    private final GoogleLoginService service = new GoogleLoginService(users, tokens, codes, new BCryptPasswordEncoder(4));
    private final User ana = User.builder().id(7L).email("ana@gmail.com").password("hash").role(Role.USER).enabled(true).build();

    @BeforeEach
    void setUp() {
        when(users.save(any())).thenAnswer(i -> i.getArgument(0));
        google("ana@gmail.com", true);
    }

    private void google(String email, boolean trusted) {
        when(tokens.verify("tok")).thenReturn(new GoogleTokens.Account("g-1", email, "Ana", "Reyes", trusted));
    }

    private static GoogleLoginRequest first() { return new GoogleLoginRequest("tok", null, null, null, null, null); }
    private static GoogleLoginRequest signUp(String code) { return new GoogleLoginRequest("tok", " Ana ", "Reyes", true, TERMS, code); }

    private static int refused(Runnable r) {
        return assertThrows(ResponseStatusException.class, r::run).getStatusCode().value();
    }

    @Test
    void aNewPersonIsAskedForNameAgeAndTermsFirstAndNothingIsSaved() {
        GoogleLoginService.Result r = service.login(first());
        assertEquals(NEW, r.status());
        assertEquals("ana@gmail.com", r.google().email());
        verify(users, never()).save(any());
        verifyNoInteractions(codes);
    }

    @Test
    void aNewPersonGetsAnAccountWithoutAPassword() {
        GoogleLoginService.Result r = service.login(signUp(null));
        assertEquals(SIGNED_IN, r.status());
        User u = r.user();
        assertEquals("Ana", u.getFirstName());
        assertEquals("g-1", u.getGoogleSub());
        assertFalse(u.getHasPassword());
        assertNotNull(u.getPassword());
        assertEquals(0, u.getGigCoins());
        assertEquals(TERMS, u.getAcceptedTermsVersion());
        assertNotNull(u.getAcceptedTermsAt());
        assertNull(u.getIdVerifiedAt());
    }

    @Test
    void aDoubleTapAsksToTryAgainInsteadOfFailing() {
        when(users.save(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk_users_google_sub"));
        ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> service.login(signUp(null)));
        assertEquals(409, e.getStatusCode().value());
        assertEquals("This was already sent. Tap Continue with Google again.", e.getReason());
    }

    @Test
    void signingUpStillNeeds18TermsAndAName() {
        assertEquals(400, refused(() -> service.login(new GoogleLoginRequest("tok", "Ana", "Reyes", false, TERMS, null))));
        assertEquals(400, refused(() -> service.login(new GoogleLoginRequest("tok", "Ana", "Reyes", true, "old", null))));
        assertEquals(400, refused(() -> service.login(new GoogleLoginRequest("tok", " ", "Reyes", true, TERMS, null))));
        verify(users, never()).save(any());
    }

    @Test
    void theSameEmailOpensTheAccountThatIsAlreadyThere() {
        google("Ana@Gmail.com", true);
        when(users.findFirstByEmailIgnoreCase("Ana@Gmail.com")).thenReturn(Optional.of(ana));
        GoogleLoginService.Result r = service.login(first());
        assertSame(ana, r.user());
        assertEquals("g-1", ana.getGoogleSub());
        assertTrue(ana.getHasPassword());
    }

    @Test
    void theGoogleAccountIsFoundEvenAfterItsEmailChanged() {
        ana.setGoogleSub("g-1");
        google("new@company.ph", false);
        when(users.findByGoogleSub("g-1")).thenReturn(Optional.of(ana));
        assertSame(ana, service.login(first()).user());
        verify(users, never()).save(any());
    }

    @Test
    void anEmailGoogleCannotVouchForNeedsACodeBeforeItOpensAnAccount() {
        google("ana@company.ph", false);
        ana.setEmail("ana@company.ph");
        when(users.findFirstByEmailIgnoreCase("ana@company.ph")).thenReturn(Optional.of(ana));
        assertEquals(CODE_NEEDED, service.login(first()).status());
        verify(codes).sendForGoogle("ana@company.ph");
        assertNull(ana.getGoogleSub());

        doThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST)).when(codes).consume("ana@company.ph", "111111");
        assertEquals(400, refused(() -> service.login(new GoogleLoginRequest("tok", null, null, null, null, "111111"))));
        assertNull(ana.getGoogleSub());

        assertEquals(SIGNED_IN, service.login(new GoogleLoginRequest("tok", null, null, null, null, "222222")).status());
        assertEquals("g-1", ana.getGoogleSub());
    }

    @Test
    void aNewPersonWithSuchAnEmailNeedsTheCodeToo() {
        google("ana@company.ph", false);
        assertEquals(NEW, service.login(first()).status());
        assertEquals(CODE_NEEDED, service.login(signUp(null)).status());
        verify(users, never()).save(any());
        assertEquals(SIGNED_IN, service.login(signUp("222222")).status());
        verify(codes).consume("ana@company.ph", "222222");
    }

    @Test
    void adminsKeepTheirPasswordLoginAndClosedAccountsStayClosed() {
        when(users.findFirstByEmailIgnoreCase("ana@gmail.com")).thenReturn(Optional.of(ana));
        ana.setRole(Role.ADMIN);
        assertEquals(403, refused(() -> service.login(first())));
        ana.setRole(Role.USER);
        ana.setEnabled(false);
        assertEquals(403, refused(() -> service.login(first())));
        assertNull(ana.getGoogleSub());
        ana.setGoogleSub("g-1");
        when(users.findByGoogleSub("g-1")).thenReturn(Optional.of(ana));
        assertEquals(403, refused(() -> service.login(first())));
        ana.setEnabled(true);
        ana.setRole(Role.ADMIN);
        assertEquals(403, refused(() -> service.login(first())));
    }

    @Test
    void anAccountAlreadyTiedToAnotherGoogleAccountIsNotTakenOver() {
        ana.setGoogleSub("g-other");
        when(users.findFirstByEmailIgnoreCase("ana@gmail.com")).thenReturn(Optional.of(ana));
        assertEquals(409, refused(() -> service.login(first())));
        assertEquals("g-other", ana.getGoogleSub());
    }
}
