package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.*;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** What a suspended account, a suspended rider and two people who blocked each other can still do, on a real database. */
@SpringBootTest
@Transactional
class SuspendedAndBlockedTest {
    @Autowired EntityManager em;
    @Autowired MerchantController merchants;
    @Autowired PropertyController properties;
    @Autowired ServiceProviderController providers;
    @Autowired JobController jobs;
    @Autowired ApplicationController applications;
    @Autowired MerchantOrderService orders;
    @Autowired StayBookingService stays;
    @Autowired StayLifecycleService stayLife;
    @Autowired RiderJobFeedService feed;
    @Autowired PartnerRiderService riders;
    @Autowired RiderDispatchNotifier dispatch;
    @Autowired BlockService blocks;

    private User owner, client, riderUser;
    private PartnerRider rider;
    private Merchant store;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .phone("09" + UUID.randomUUID().toString().substring(0, 9)).idVerifiedAt(ManilaTime.now())
            .gcashAccountName("A").gcashNumber("09171234567").gcashQrUrl("https://x.test/qr").gigCoins(1000).build());
    }

    private void as(User u) {
        em.flush();
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), null, "ROLE_USER"));
    }

    private static int refused(Runnable r) {
        return assertThrows(ResponseStatusException.class, r::run).getStatusCode().value();
    }

    private MerchantOrder order(MerchantOrderStatus status, PartnerRider by) {
        return save(MerchantOrder.builder().merchant(store).client(client).rider(by).status(status).itemSubtotal(200.0).deliveryFee(39)
            .paymentMethod(RiderPaymentMethod.COD).dropoffLat(15.2).dropoffLng(120.5).dropoffLabel("Home").searchStartedAt(ManilaTime.now()).build());
    }

    private long told(User u, String title) {
        em.flush();
        return em.createQuery("SELECT COUNT(n) FROM Notification n WHERE n.user = :u AND n.title = :t", Long.class)
            .setParameter("u", u).setParameter("t", title).getSingleResult();
    }

    @BeforeEach
    void people() {
        owner = user("Owner"); client = user("Client"); riderUser = user("Rider");
        store = save(Merchant.builder().owner(owner).name("Store").barangay("B").city("C").lat(15.2).lng(120.5).isOpen(true).open24Hours(true).isVerified(true).isActive(true).build());
        rider = save(PartnerRider.builder().user(riderUser).status(PartnerRiderStatus.APPROVED).vehicleType(RiderVehicleType.BICYCLE)
            .validIdUrl("https://x.test/l").isAvailable(true).lastLat(15.2).lastLng(120.5).build());
    }

    @AfterEach
    void out() { SecurityContextHolder.clearContext(); }

    @Test
    void aSuspendedOwnerIsNotShownAndCannotBeBooked() {
        Property inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).city("C").barangay("B").isVerified(true).isActive(true).build());
        RoomType room = save(RoomType.builder().property(inn).name("Room").pricePerNight(500.0).maxGuests(2).unitCount(1).isActive(true).build());
        ServiceProvider cleaner = save(ServiceProvider.builder().owner(owner).name("Cleaners").category(ServiceCategory.CLEANING).barangay("B").city("C")
            .isAvailable(true).isVerified(true).isActive(true).build());
        ServicePackage basic = save(ServicePackage.builder().provider(cleaner).name("Basic").rate(300.0).isActive(true).build());
        JobPost gig = save(JobPost.builder().poster(owner).title("Clean").description("d").category(JobCategory.CLEANING).amount(500.0)
            .timing(JobTiming.FLEXIBLE).compensationType(CompensationType.FIXED).status(JobStatus.OPEN).build());
        as(client);
        orders.requireOrderable(store); // the starting point: all of it works
        assertTrue(shown(inn, cleaner, gig));

        em.find(User.class, owner.getId()).setEnabled(false);
        em.flush();
        em.clear();
        assertFalse(merchants.search(null, null, null, null, null, 0, 50, false).stream().anyMatch(m -> m.getId().equals(store.getId())));
        assertFalse(properties.search(null, null, null, null, null, null, null, 0, 50, false).stream().anyMatch(p -> p.getId().equals(inn.getId())));
        assertFalse(providers.search(null, null, null, null, null, 0, 50, false).stream().anyMatch(p -> p.getId().equals(cleaner.getId())));
        assertFalse(jobs.search(null, null, null, null, null, null, null, null, null, null, 0, 50, false).stream().anyMatch(j -> j.getId().equals(gig.getId())));
        assertEquals(404, refused(() -> merchants.get(store.getId())));
        assertEquals(404, refused(() -> properties.get(inn.getId(), null, null)));
        assertEquals(404, refused(() -> providers.get(cleaner.getId())));

        assertEquals(409, refused(() -> orders.requireOrderable(em.find(Merchant.class, store.getId()))));
        CreateStayRequest stay = new CreateStayRequest();
        stay.setRoomTypeId(room.getId()); stay.setCheckIn(ManilaTime.today().plusDays(3)); stay.setCheckOut(ManilaTime.today().plusDays(4));
        stay.setQuantity(1); stay.setGuests(1); stay.setPaymentMethod(PaymentMethod.CASH);
        assertEquals(404, refused(() -> stays.book(em.find(User.class, client.getId()), stay)));
        CreateServiceGigRequest service = new CreateServiceGigRequest();
        service.setProviderId(cleaner.getId()); service.setPackageIds(List.of(basic.getId())); service.setPaymentMethods(List.of(PaymentMethod.CASH));
        service.setTiming(JobTiming.FLEXIBLE);
        assertEquals(409, refused(() -> jobs.createFromService(service)));
        CreateGigsterBookingRequest booking = new CreateGigsterBookingRequest();
        booking.setGigsterId(owner.getId()); booking.setServiceIds(List.of(1L));
        assertEquals("This gigster can't take bookings right now",
            assertThrows(ResponseStatusException.class, () -> jobs.createFromGigster(booking)).getReason());
        assertEquals("This gig is no longer open",
            assertThrows(ResponseStatusException.class, () -> jobs.apply(gig.getId(), null)).getReason());
    }

    @Test
    void aPausedOwnerTakesNoNewBookingsUntilThePauseEnds() {
        Property inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).city("C").barangay("B").isVerified(true).isActive(true).build());
        RoomType room = save(RoomType.builder().property(inn).name("Room").pricePerNight(500.0).maxGuests(2).unitCount(5).isActive(true).build());
        ServiceProvider cleaner = save(ServiceProvider.builder().owner(owner).name("Cleaners").category(ServiceCategory.CLEANING).barangay("B").city("C")
            .isAvailable(true).isVerified(true).isActive(true).build());
        ServicePackage basic = save(ServicePackage.builder().provider(cleaner).name("Basic").rate(300.0).isActive(true).build());
        em.flush();
        em.refresh(cleaner);
        CreateStayRequest stay = new CreateStayRequest();
        stay.setRoomTypeId(room.getId()); stay.setCheckIn(ManilaTime.today().plusDays(3)); stay.setCheckOut(ManilaTime.today().plusDays(4));
        stay.setQuantity(1); stay.setGuests(1); stay.setPaymentMethod(PaymentMethod.CASH);
        CreateServiceGigRequest service = new CreateServiceGigRequest();
        service.setProviderId(cleaner.getId()); service.setPackageIds(List.of(basic.getId())); service.setPaymentMethods(new java.util.ArrayList<>(List.of(PaymentMethod.CASH)));
        service.setTiming(JobTiming.FLEXIBLE);
        User helper = user("Helper");
        save(BusinessStaff.builder().kind(BusinessKind.PROPERTY).businessId(inn.getId()).user(helper).active(true).build());
        as(client);
        stays.book(client, stay);
        Long gigId = jobs.createFromService(service).getId(); // both were asked before the pause
        em.flush();
        Long stayId = em.createQuery("SELECT b.id FROM StayBooking b WHERE b.guest = :g", Long.class).setParameter("g", client).getSingleResult();
        Long applicationId = em.createQuery("SELECT a.id FROM Application a WHERE a.job.id = :j", Long.class).setParameter("j", gigId).getSingleResult();
        java.util.Map<String, String> yes = java.util.Map.of("response", "accept");

        owner.setPausedUntil(ManilaTime.now().plusDays(7));
        em.flush();
        assertEquals("409 409", refused(() -> stays.book(client, stay)) + " " + refused(() -> jobs.createFromService(service)));
        as(owner);
        assertEquals(403, refused(() -> stayLife.confirm(owner, stayId)));
        assertEquals(409, refused(() -> stayLife.confirm(helper, stayId)));
        assertEquals(403, refused(() -> applications.respondInvitation(applicationId, yes)));

        owner.setPausedUntil(ManilaTime.now().minusMinutes(1));
        em.flush();
        stayLife.confirm(helper, stayId);
        applications.respondInvitation(applicationId, yes);
        assertEquals(JobStatus.IN_PROGRESS, em.find(JobPost.class, gigId).getStatus());
    }

    private boolean shown(Property inn, ServiceProvider cleaner, JobPost gig) {
        em.flush();
        em.clear();
        return merchants.search(null, null, null, null, null, 0, 50, false).stream().anyMatch(m -> m.getId().equals(store.getId()))
            && properties.search(null, null, null, null, null, null, null, 0, 50, false).stream().anyMatch(p -> p.getId().equals(inn.getId()))
            && providers.search(null, null, null, null, null, 0, 50, false).stream().anyMatch(p -> p.getId().equals(cleaner.getId()))
            && jobs.search(null, null, null, null, null, null, null, null, null, null, 0, 50, false).stream().anyMatch(j -> j.getId().equals(gig.getId()));
    }

    @Test
    void aSuspendedRiderFinishesWhatTheyHoldAndTakesNothingNew() {
        MerchantOrder held = order(MerchantOrderStatus.READY_FOR_PICKUP, rider), open = order(MerchantOrderStatus.SEARCHING_RIDER, null);
        rider.setStatus(PartnerRiderStatus.SUSPENDED);
        rider.setIsAvailable(false);
        as(riderUser);
        assertEquals(List.of(held.getId()), feed.active().stream().map(RiderJobDTO::id).toList());
        riders.updateLocation(15.2, 120.5);
        assertEquals(MerchantOrderStatus.PICKED_UP, orders.pickedUp(held.getId()).getStatus());

        assertEquals(403, refused(() -> feed.available(null, null)));
        assertEquals(403, refused(() -> riders.setAvailable(true)));
        assertEquals(403, refused(() -> orders.accept(open.getId())));
        rider.setStatus(PartnerRiderStatus.REJECTED);
        em.flush();
        assertEquals(403, refused(() -> feed.active()));
    }

    @Test
    void someoneTheClientOrTheStoreBlockedDoesNotDeliver() {
        for (User other : List.of(client, owner)) {
            MerchantOrder open = order(MerchantOrderStatus.SEARCHING_RIDER, null);
            as(riderUser);
            assertTrue(feed.available(null, null).stream().anyMatch(j -> j.id().equals(open.getId())));
            blocks.block(other, riderUser.getId());
            em.flush();
            assertFalse(feed.available(null, null).stream().anyMatch(j -> j.id().equals(open.getId())));
            var e = assertThrows(ResponseStatusException.class, () -> orders.accept(open.getId()));
            assertEquals("Another rider took this", e.getReason()); // never says who blocked whom
            dispatch.dispatch(open);
            assertEquals(0, told(riderUser, "New delivery job nearby"));
            blocks.unblock(other, riderUser.getId());
            em.flush();
        }
        dispatch.dispatch(order(MerchantOrderStatus.SEARCHING_RIDER, null));
        assertEquals(1, told(riderUser, "New delivery job nearby"));
    }
}
