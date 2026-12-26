package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static com.wegotcha.backend.domain.BusinessKind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class BusinessStaffServiceTest {
    private final BusinessStaffRepository rows = mock(BusinessStaffRepository.class);
    private final StaffActionRepository actions = mock(StaffActionRepository.class);
    private final MerchantRepository merchants = mock(MerchantRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final BusinessStaffService service = new BusinessStaffService(rows, actions, merchants,
        mock(ServiceProviderRepository.class), mock(PropertyRepository.class), users, currentUser, notifications);

    private final User owner = User.builder().id(1L).firstName("Nicole").email("o@example.test").role(Role.USER).build();
    private final User ana = User.builder().id(2L).firstName("Ana").email("ana@example.test").role(Role.USER).idVerifiedAt(ManilaTime.now()).build();
    private final User stranger = User.builder().id(9L).role(Role.USER).build();
    private final BusinessStaff row = BusinessStaff.builder().id(7L).kind(MERCHANT).businessId(5L).user(ana).active(true).build();

    @BeforeEach
    void setUp() {
        when(merchants.findById(5L)).thenReturn(Optional.of(Merchant.builder().id(5L).name("Bakery").owner(owner).isOpen(true).build()));
        when(rows.findByKindAndBusinessIdAndUserId(MERCHANT, 5L, 2L)).thenReturn(Optional.of(row));
        when(rows.findById(7L)).thenReturn(Optional.of(row));
        when(rows.save(any())).thenAnswer(i -> i.getArgument(0));
        when(users.findFirstByEmailIgnoreCase("ana@example.test")).thenReturn(Optional.of(ana));
    }

    private void as(User u) { when(currentUser.requireNonAdmin()).thenReturn(u); }

    private static void refused(int status, org.junit.jupiter.api.function.Executable call) {
        assertEquals(status, assertThrows(ResponseStatusException.class, call).getStatusCode().value());
    }

    @Test
    void staffActForTheOwnerOnlyInTheirOwnBusinessAndOnlyOnceAccepted() {
        assertSame(owner, service.actFor(owner, MERCHANT, 5L, owner, true));
        assertSame(owner, service.actFor(ana, MERCHANT, 5L, owner, false));
        assertNull(service.actFor(ana, MERCHANT, 6L, owner, false));   // another store
        assertNull(service.actFor(ana, PROPERTY, 5L, owner, false));   // same number, other kind
        assertNull(service.actFor(stranger, MERCHANT, 5L, owner, false));
        row.setActive(false);
        assertNull(service.actFor(ana, MERCHANT, 5L, owner, false));   // invited only
    }

    @Test
    void paymentsNeedTheSwitch() {
        refused(403, () -> service.actFor(ana, MERCHANT, 5L, owner, true));
        row.setCanConfirmPayments(true);
        assertSame(owner, service.actFor(ana, MERCHANT, 5L, owner, true));
    }

    @Test
    void nobodyCanBeOnBothSides() {
        refused(403, () -> service.actFor(ana, MERCHANT, 5L, owner, false, stranger, ana));
        assertSame(owner, service.actFor(ana, MERCHANT, 5L, owner, false, stranger, null));
    }

    @Test
    void onlyTheOwnerManagesStaff() {
        for (User no : List.of(ana, stranger)) {
            as(no);
            refused(403, () -> service.list(MERCHANT, 5L));
            refused(403, () -> service.actions(MERCHANT, 5L));
            refused(403, () -> service.add(MERCHANT, 5L, "ana@example.test"));
            refused(403, () -> service.allowPayments(7L, true));
        }
        as(stranger);
        refused(403, () -> service.remove(7L));
        verify(rows, never()).delete(any());
        as(ana); // leaving is allowed
        service.remove(7L);
        verify(rows).delete(row);
    }

    @Test
    void anInviteHidesTheNameAndNeedsAVerifiedIdToAccept() {
        as(owner);
        BusinessStaffService.StaffRow added = service.add(MERCHANT, 5L, "  ana@example.test ");
        assertNull(added.name());
        assertFalse(added.active());
        verify(notifications).notify(eq(ana), eq(owner), eq(NotificationType.ACCOUNT), any(), contains("Bakery"), eq("/profile/businesses"), any());
        refused(404, () -> service.add(MERCHANT, 5L, "nobody@example.test"));
        when(users.findFirstByEmailIgnoreCase("o@example.test")).thenReturn(Optional.of(owner));
        refused(409, () -> service.add(MERCHANT, 5L, "o@example.test"));
        when(rows.findByKindAndBusinessIdOrderById(MERCHANT, 5L)).thenReturn(List.of(row));
        refused(409, () -> service.add(MERCHANT, 5L, "ana@example.test"));

        row.setActive(false);
        ana.setIdVerifiedAt(null);
        as(ana);
        refused(403, () -> service.accept(7L));
        ana.setIdVerifiedAt(ManilaTime.now());
        service.accept(7L);
        assertTrue(row.isActive());
        as(stranger);
        refused(404, () -> service.accept(7L));
    }

    @Test
    void whatStaffDoIsRecordedButNotWhatTheOwnerDoes() {
        as(owner);
        service.setOpen(5L, false);
        verifyNoInteractions(actions);
        as(ana);
        service.setOpen(5L, true);
        verify(actions).save(argThat(a -> a.getUser() == ana && a.getAction().equals("Opened the store")));
        as(stranger);
        refused(403, () -> service.setOpen(5L, false));
    }

    @Test
    void staffGetACopyOfTheOwnersAlertThatOpensTheirWorkPage() {
        when(rows.findByKindAndBusinessIdAndActiveTrue(MERCHANT, 5L)).thenReturn(List.of(row));
        service.alertStaff(MERCHANT, 5L, null, NotificationType.ORDER, "New order", "b", "k");
        verify(notifications).notify(ana, null, NotificationType.ORDER, "New order", "b", "/work/merchant/5", "k");
    }
}
