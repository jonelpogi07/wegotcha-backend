package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.UserRepository;
import jakarta.persistence.EntityListeners;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminAlertsTest {
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final AdminAlerts alerts = new AdminAlerts(publisher);
    private final User ana = User.builder().id(5L).firstName("Ana").lastName("Cruz").build();

    private AdminAlerts.Alert last(int times) {
        ArgumentCaptor<Object> c = ArgumentCaptor.forClass(Object.class);
        verify(publisher, atLeast(times)).publishEvent(c.capture());
        List<AdminAlerts.Alert> sent = c.getAllValues().stream().filter(AdminAlerts.Alert.class::isInstance).map(AdminAlerts.Alert.class::cast).toList();
        assertEquals(times, sent.size());
        return sent.get(sent.size() - 1);
    }

    private String linkOfNew(Object saved) {
        clearInvocations(publisher);
        alerts.created(saved);
        AdminAlerts.Alert a = last(1);
        assertEquals(5L, a.userId());
        return a.link();
    }

    @Test
    void everyRequestAnAdminAnswersOpensItsTab() {
        assertEquals("/admin?tab=topups", linkOfNew(GigcoinTopupRequest.builder().id(1L).user(ana).build()));
        assertEquals("/admin?tab=riders", linkOfNew(PartnerRider.builder().id(1L).user(ana).build()));
        assertEquals("/admin?tab=merchants", linkOfNew(Merchant.builder().id(1L).owner(ana).build()));
        assertEquals("/admin?tab=services", linkOfNew(ServiceProvider.builder().id(1L).owner(ana).build()));
        assertEquals("/admin?tab=properties", linkOfNew(Property.builder().id(1L).owner(ana).build()));
        assertEquals("/admin?tab=disputes", linkOfNew(Report.builder().id(1L).reporter(ana).build()));
        assertEquals("/admin?tab=disputes", linkOfNew(Appeal.builder().id(1L).appellant(ana).build()));
    }

    @Test
    void complaintsOpenTheComplaintsPage() {
        for (ReportType type : List.of(ReportType.USER_REPORT, ReportType.LISTING_REPORT)) {
            assertEquals("/admin?tab=reports", linkOfNew(Report.builder().id(1L).reporter(ana).type(type).build()));
        }
        assertEquals("/admin?tab=disputes", linkOfNew(Report.builder().id(1L).reporter(ana).type(ReportType.CHAT_REPORT).build()));
    }

    @Test
    void theRecordsAreConnected() {
        for (Class<?> c : List.of(GigcoinTopupRequest.class, PartnerRider.class, Merchant.class, ServiceProvider.class,
                Property.class, Report.class, Appeal.class)) {
            EntityListeners l = c.getAnnotation(EntityListeners.class);
            assertNotNull(l, c.getSimpleName());
            assertArrayEquals(new Class<?>[]{AdminAlerts.class}, l.value());
        }
    }

    @Test
    void aRiderWhoAppliesAgainAlertsAgain() {
        PartnerRider p = PartnerRider.builder().id(1L).user(ana).updatedAt(LocalDateTime.of(2026, 12, 24, 9, 0)).build();
        alerts.created(p);
        String first = last(1).key();
        p.setUpdatedAt(LocalDateTime.of(2026, 12, 24, 10, 0));
        alerts.changed(p);
        assertNotEquals(first, last(2).key());
    }

    @Test
    void changesThatNeedNoAnswerStayQuiet() {
        alerts.changed(PartnerRider.builder().id(1L).user(ana).status(PartnerRiderStatus.APPROVED).build());
        alerts.changed(Property.builder().id(1L).owner(ana).isVerified(true).isActive(true).build());
        alerts.changed(Property.builder().id(1L).owner(ana).isVerified(false).isActive(false).build());
        alerts.changed(Merchant.builder().id(1L).owner(ana).build());
        alerts.changed(Report.builder().id(1L).reporter(ana).build());
        verifyNoInteractions(publisher);
    }

    @Test
    void aPropertyTurnedOnAgainWaitsForReview() {
        alerts.changed(Property.builder().id(1L).owner(ana).isVerified(false).isActive(true).build());
        assertEquals("/admin?tab=properties", last(1).link());
    }

    @Test
    void whoReportsHearsThatItArrived() {
        alerts.created(Report.builder().id(9L).reporter(ana).build());
        verify(publisher).publishEvent(new AdminAlerts.ReportReceived(5L, 9L));

        UserRepository users = mock(UserRepository.class);
        NotificationService notifications = mock(NotificationService.class);
        when(users.findById(5L)).thenReturn(Optional.of(ana));
        new AdminAlertNotifier(users, notifications).onReportReceived(new AdminAlerts.ReportReceived(5L, 9L));
        verify(notifications).notify(ana, null, com.wegotcha.backend.domain.NotificationType.REPORT, "We got your report",
            "We will answer within 7 days.", null, "report-received:9");
    }

    @Test
    void onlyAdminsWhoCanSignInAreTold() {
        UserRepository users = mock(UserRepository.class);
        NotificationService notifications = mock(NotificationService.class);
        User admin = User.builder().id(1L).enabled(true).build();
        User stopped = User.builder().id(2L).enabled(false).build();
        when(users.findByRole(Role.ADMIN)).thenReturn(List.of(admin, stopped));
        when(users.findById(5L)).thenReturn(Optional.of(ana));

        new AdminAlertNotifier(users, notifications).onAlert(new AdminAlerts.Alert(5L, "New top-up", "sent a payment.", "/admin?tab=topups", "k"));

        verify(notifications).notify(admin, null, NotificationType.ACCOUNT, "New top-up", "Ana Cruz sent a payment.", "/admin?tab=topups", "k");
        verifyNoMoreInteractions(notifications);
    }
}
