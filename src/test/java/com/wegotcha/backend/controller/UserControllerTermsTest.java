package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.LegalConstants;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.AcceptTermsRequest;
import com.wegotcha.backend.dto.UserDTO;
import com.wegotcha.backend.repository.GigsterServiceRepository;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.service.AccountDeletionService;
import com.wegotcha.backend.service.AccountExportService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserControllerTermsTest {
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final UserRepository users = mock(UserRepository.class);
    private final GigsterServiceRepository services = mock(GigsterServiceRepository.class);
    private final UserController controller = new UserController(org.mockito.Mockito.mock(com.wegotcha.backend.service.OpenFees.class), currentUser, users,
        mock(com.wegotcha.backend.repository.ReviewRepository.class), services,
        mock(AccountExportService.class), mock(AccountDeletionService.class), org.mockito.Mockito.mock(com.wegotcha.backend.service.BlockService.class), mock(com.wegotcha.backend.service.NotificationService.class), mock(com.wegotcha.backend.service.EmailSender.class), mock(org.springframework.context.ApplicationEventPublisher.class));

    @Test
    void acceptTermsCurrentVersionUpdatesUser() {
        User u = User.builder().id(1L).build();
        when(currentUser.get()).thenReturn(u);
        when(services.findByOwnerIdOrderBySortOrderAscIdAsc(1L)).thenReturn(List.of());

        UserDTO dto = controller.acceptTerms(new AcceptTermsRequest(LegalConstants.CURRENT_LEGAL_VERSION));

        assertEquals(LegalConstants.CURRENT_LEGAL_VERSION, u.getAcceptedTermsVersion());
        assertNotNull(u.getAcceptedTermsAt());
        assertEquals(LegalConstants.CURRENT_LEGAL_VERSION, dto.getAcceptedTermsVersion());
        verify(users).save(u);
    }

    @Test
    void acceptTermsWrongVersionReturns400() {
        when(currentUser.get()).thenReturn(User.builder().id(1L).build());
        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> controller.acceptTerms(new AcceptTermsRequest("2020-01-01")));
        assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        verify(users, never()).save(any());
    }
}
