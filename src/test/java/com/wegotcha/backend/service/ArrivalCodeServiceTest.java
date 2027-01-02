package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.*;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;

import static com.wegotcha.backend.domain.ArrivalCode.Kind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ArrivalCodeServiceTest {
    private final ArrivalCodeRepository codes = mock(ArrivalCodeRepository.class);
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository apps = mock(ApplicationRepository.class);
    private final MerchantOrderRepository orders = mock(MerchantOrderRepository.class);
    private final StayBookingRepository stays = mock(StayBookingRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final EntityManager em = mock(EntityManager.class);
    private final ArrivalCodeService service = new ArrivalCodeService(codes, jobs, apps, orders, stays, currentUser, notifications, em, com.wegotcha.backend.support.TestStaff.none());

    private final User client = User.builder().id(1L).role(Role.USER).build();
    private final User worker = User.builder().id(2L).role(Role.USER).build();
    private final User store = User.builder().id(3L).role(Role.USER).build();
    private final User stranger = User.builder().id(9L).role(Role.USER).build();
    private final User admin = User.builder().id(8L).role(Role.ADMIN).build();
    // A service booking: the hired "gigster" is the provider's owner.
    private final JobPost job = JobPost.builder().id(70L).title("Clean").poster(client).status(JobStatus.IN_PROGRESS)
        .sourceType(GigSourceType.SERVICE).targetProviderId(4L).acceptedApplicationId(77L).build();
    private final MerchantOrder order = MerchantOrder.builder().id(50L).client(client)
        .merchant(Merchant.builder().id(5L).owner(store).build()).rider(PartnerRider.builder().id(6L).user(worker).build()).build();
    private final StayBooking stay = StayBooking.builder().id(12L).guest(client).status(StayStatus.CONFIRMED)
        .property(Property.builder().id(3L).owner(store).build()).build();
    private final ArrivalCode code = ArrivalCode.builder().pin("0427").build();

    @BeforeEach
    void setUp() {
        when(jobs.findById(70L)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(70L)).thenReturn(Optional.of(job));
        when(apps.findById(77L)).thenReturn(Optional.of(Application.builder().id(77L).applicant(worker).build()));
        when(orders.findById(50L)).thenReturn(Optional.of(order));
        when(stays.findById(12L)).thenReturn(Optional.of(stay));
        when(codes.findByKindAndRefId(any(), any())).thenReturn(Optional.of(code));
        when(codes.findForUpdate(any(), any())).thenReturn(Optional.of(code));
    }

    private void as(User u) {
        when(currentUser.get()).thenReturn(u);
        when(currentUser.requireNonAdmin()).thenReturn(u);
    }

    private static void refused(int status, String text, org.junit.jupiter.api.function.Executable call) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, call);
        assertEquals(status, e.getStatusCode().value());
        assertTrue(e.getReason().contains(text), e.getReason());
    }

    @Test
    void onlyTheSideThatShowsTheCodeOrAnAdminCanReadIt() {
        for (User ok : new User[]{client, admin}) {
            as(ok);
            assertEquals("0427", service.show(GIG, 70L));
        }
        for (User no : new User[]{worker, stranger}) {
            as(no);
            refused(404, "Not found", () -> service.show(GIG, 70L));
            refused(404, "Not found", () -> service.show(STAY, 12L));
        }
    }

    @Test
    void pickupIsShownByTheStoreAndDeliveryByTheClient() {
        order.setStatus(MerchantOrderStatus.READY_FOR_PICKUP);
        as(store);
        assertEquals("0427", service.show(PICKUP, 50L));
        as(client);
        refused(404, "Not found", () -> service.show(PICKUP, 50L));
        refused(409, "no code", () -> service.show(DELIVERY, 50L)); // not on the way yet
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        assertEquals("0427", service.show(DELIVERY, 50L));
    }

    @Test
    void theRightPinPassesForEachArrivingSide() {
        as(worker);
        service.check(GIG, 70L, " 0427 ");
        order.setStatus(MerchantOrderStatus.READY_FOR_PICKUP);
        service.check(PICKUP, 50L, "0427");
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        service.check(DELIVERY, 50L, "0427");
        as(store);
        service.check(STAY, 12L, "0427");
        verify(em, times(4)).clear();
    }

    @Test
    void fiveWrongPinsLockTheCodeEvenForTheRightPin() {
        as(worker);
        refused(409, "4 tries left", () -> service.check(GIG, 70L, "1111"));
        for (int i = 0; i < 3; i++) refused(409, "left", () -> service.check(GIG, 70L, null));
        refused(409, "Too many", () -> service.check(GIG, 70L, "1111"));
        refused(409, "Too many", () -> service.check(GIG, 70L, "0427"));
        code.setLockedUntil(ManilaTime.now().minusSeconds(1));
        service.check(GIG, 70L, "0427");
    }

    @Test
    void aCodeNobodyOpenedYetSaysWhoOpensItAndCountsNoTry() {
        order.setStatus(MerchantOrderStatus.PICKED_UP);
        when(codes.findForUpdate(any(), any())).thenReturn(Optional.empty());
        as(worker);
        refused(409, "Ask the client to open this gig and tap Show arrival code", () -> service.check(GIG, 70L, "0427"));
        refused(409, "not the store's pickup PIN", () -> service.check(DELIVERY, 50L, "0427"));
        refused(409, "Show delivery code", () -> service.check(DELIVERY, 50L, "0427"));
        order.setStatus(MerchantOrderStatus.READY_FOR_PICKUP);
        refused(409, "Ask the store to open this order and tap Show pickup code", () -> service.check(PICKUP, 50L, "0427"));
        as(store);
        refused(409, "Ask the guest to open this stay and tap Show check-in code", () -> service.check(STAY, 12L, "0427"));
        verify(codes, never()).save(any());
    }

    @Test
    void aWrongPinIsSavedEvenThoughItIsRefused() throws Exception {
        Transactional tx = ArrivalCodeService.class.getMethod("check", ArrivalCode.Kind.class, Long.class, String.class)
            .getAnnotation(Transactional.class);
        assertArrayEquals(new Class[]{ResponseStatusException.class}, tx.noRollbackFor());
        // An outer transaction would roll the counter back anyway.
        assertNull(ArrivalCodeController.class.getAnnotation(Transactional.class));
        assertNull(ArrivalCodeController.class.getMethod("enter", ArrivalCode.Kind.class, Long.class, Map.class).getAnnotation(Transactional.class));
    }

    @Test
    void aStrangerCannotUseUpTheTries() {
        for (User no : new User[]{stranger, client}) {
            as(no);
            refused(404, "Not found", () -> service.check(GIG, 70L, "1111"));
        }
        assertEquals(0, code.getAttempts());
    }

    @Test
    void arrivingOnceClosesTheCode() {
        service.arrive(70L);
        var first = job.getArrivedAt();
        assertNotNull(first);
        service.arrive(70L);
        assertSame(first, job.getArrivedAt());
        as(worker);
        refused(409, "already used", () -> service.check(GIG, 70L, "0427"));
    }

    @Test
    void theControllerRunsTheRightStepAndOnlyAfterTheCheck() {
        ArrivalCodeService codeService = mock(ArrivalCodeService.class);
        MerchantOrderService orderService = mock(MerchantOrderService.class);
        StayLifecycleService stayService = mock(StayLifecycleService.class);
        as(store);
        var c = new ArrivalCodeController(codeService, orderService, stayService, currentUser);
        c.enter(GIG, 70L, Map.of("pin", "0427"));
        c.enter(PICKUP, 50L, Map.of("pin", "0427"));
        c.enter(DELIVERY, 51L, Map.of("pin", "0427"));
        c.enter(STAY, 12L, Map.of("pin", "0427"));
        verify(codeService).arrive(70L);
        verify(orderService).pickedUp(50L);
        verify(orderService).delivered(51L);
        verify(stayService).checkIn(store, 12L);

        doThrow(new ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT)).when(codeService).check(DELIVERY, 52L, "1");
        assertThrows(ResponseStatusException.class, () -> c.enter(DELIVERY, 52L, Map.of("pin", "1")));
        verify(orderService, never()).delivered(52L);
    }

    @Test
    void theOldOneTapEndpointsNoLongerSkipTheCode() {
        MerchantOrderService orderService = mock(MerchantOrderService.class);
        StayLifecycleService stayService = mock(StayLifecycleService.class);
        var oc = new MerchantOrderController(orderService, mock(OrderRouteService.class));
        var sc = new StayController(mock(StayBookingService.class), stayService, stays, currentUser, com.wegotcha.backend.support.TestStaff.none(), org.mockito.Mockito.mock(com.wegotcha.backend.repository.PropertyRepository.class));
        refused(409, "QR code or PIN", () -> oc.pickedUp(50L));
        refused(409, "QR code or PIN", () -> oc.delivered(50L));
        refused(409, "QR code or PIN", () -> sc.checkIn(12L));
        verifyNoInteractions(orderService, stayService);
    }

    @Test
    void noShowIsReportableOnlyUntilTheCodeIsUsedButACancellationAlwaysIs() {
        ReportService.requireNoShowReportable(job, 1L);
        job.setArrivedAt(ManilaTime.now());
        refused(409, "arrival code was used", () -> ReportService.requireNoShowReportable(job, 1L));
        job.setStatus(JobStatus.COMPLETED);
        refused(409, "arrival code was used", () -> ReportService.requireNoShowReportable(job, 1L));
        job.setArrivedAt(null); // completed before codes existed
        refused(409, "in progress", () -> ReportService.requireNoShowReportable(job, 1L));
        job.setStatus(JobStatus.CANCELLED);
        job.setArrivedAt(ManilaTime.now());
        ReportService.requireNoShowReportable(job, 1L);
    }

    @Test
    void theStaleSweepLeavesPeoplesReportsAlone() throws Exception {
        String query = MerchantOrderRepository.class.getMethod("flagStale", java.time.LocalDateTime.class, java.time.LocalDateTime.class, String.class)
            .getAnnotation(org.springframework.data.jpa.repository.Query.class).value();
        for (String reason : MerchantOrderService.DISPUTES) assertTrue(query.contains("'" + reason + "'"), reason);
    }
}
