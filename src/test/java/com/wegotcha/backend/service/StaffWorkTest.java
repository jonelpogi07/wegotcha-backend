package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.*;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Staff through the real endpoints and a real database: what they can do, what stays with the owner. Everything is rolled back. */
@SpringBootTest
@Transactional
class StaffWorkTest {
    @Autowired EntityManager em;
    @Autowired BusinessStaffRepository staffRows;
    @Autowired StaffActionRepository actions;
    @Autowired NotificationRepository notifications;
    @Autowired MerchantOrderService orders;
    @Autowired OrderRouteService routes;
    @Autowired MerchantController merchants;
    @Autowired PropertyController properties;
    @Autowired ServiceProviderController providers;
    @Autowired StayController stays;
    @Autowired ApplicationController applications;
    @Autowired JobController jobs;
    @Autowired ChatController chat;
    @Autowired ArrivalCodeService codes;
    @Autowired BusinessStaffService staff;

    private User owner, ana, customer;
    private Merchant store, otherStore;
    private Property inn;
    private RoomType room;
    private ServiceProvider cleaner;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@Example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .phone("09" + UUID.randomUUID().toString().substring(0, 9)).gigCoins(1000).idVerifiedAt(ManilaTime.now()).gcashNumber("0999-" + first).gcashAccountName(first).gcashQrUrl("https://res.cloudinary.com/x/q.png").build());
    }

    private void as(User u) { SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), "x", "ROLE_USER")); }

    private static void refused(Executable call) {
        assertEquals(403, assertThrows(ResponseStatusException.class, call).getStatusCode().value());
    }

    private BusinessStaff hire(BusinessKind kind, Long id, User u) {
        return save(BusinessStaff.builder().kind(kind).businessId(id).user(u).active(true).build());
    }

    private Merchant store(User o, String name) {
        return save(Merchant.builder().owner(o).name(name).barangay("B").city("C").isVerified(true).isActive(true).isOpen(true).build());
    }

    private MerchantOrder order(Merchant m, MerchantOrderStatus s) {
        MerchantOrder o = save(MerchantOrder.builder().merchant(m).client(customer).status(s).statusChangedAt(ManilaTime.now())
            .paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT).itemSubtotal(100.0).deliveryFee(39).dropoffLat(14.0).dropoffLng(121.0)
            .barangay("B").city("C").items(new ArrayList<>()).build());
        em.flush();
        return o;
    }

    private StayBooking stay(StayStatus s) {
        StayBooking b = save(StayBooking.builder().guest(customer).property(inn).roomType(room).quantity(1).guests(1).totalPrice(500.0).paymentMethod(PaymentMethod.values()[0]).serviceFeePercent(10).originalTotal(500.0)
            .checkIn(ManilaTime.today()).checkOut(ManilaTime.today().plusDays(1)).status(s).build());
        em.flush();
        return b;
    }

    private Application booking() {
        JobPost j = save(JobPost.builder().title("Clean").description("d").category(JobCategory.CLEANING).compensationType(CompensationType.FIXED)
            .amount(300.0).barangay("B").city("C").timing(JobTiming.values()[0]).poster(customer).status(JobStatus.OPEN).sourceType(GigSourceType.SERVICE)
            .visibility(GigVisibility.DIRECT).targetProviderId(cleaner.getId()).isScreened(true).build());
        Application a = save(Application.builder().job(j).applicant(owner).status(ApplicationStatus.INVITED).build());
        em.flush();
        return a;
    }

    @BeforeEach
    void setUp() {
        // Live has this index and this default from a migration; the test database is built by Hibernate.
        em.createNativeQuery("CREATE UNIQUE INDEX IF NOT EXISTS uk_arrival_codes_test ON arrival_codes (kind, ref_id)").executeUpdate();
        em.createNativeQuery("ALTER TABLE arrival_codes ALTER COLUMN attempts SET DEFAULT 0").executeUpdate();
        owner = user("Olive"); ana = user("Ana"); customer = user("Cy");
        store = store(owner, "Bakery"); otherStore = store(user("Other"), "Other store");
        inn = save(Property.builder().owner(owner).name("Inn").type(PropertyType.values()[0]).description("d").lat(14.0).lng(121.0).barangay("B").city("C").isVerified(true).isActive(true).build());
        room = save(RoomType.builder().property(inn).name("Single").description("d").pricePerNight(500.0).maxGuests(2).unitCount(2).isActive(true).build());
        cleaner = save(ServiceProvider.builder().owner(owner).name("Cleaners").bio("b").lat(14.0).lng(121.0).category(ServiceCategory.CLEANING).barangay("B").city("C").isVerified(true).isActive(true).build());
        em.flush();
    }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    @Test
    void storeStaffWorkOneStoreOnlyAndAccessStopsWhenRemoved() {
        BusinessStaff row = hire(BusinessKind.MERCHANT, store.getId(), ana);
        MerchantOrder mine = order(store, MerchantOrderStatus.PENDING_MERCHANT), other = order(otherStore, MerchantOrderStatus.PENDING_MERCHANT);
        MerchantProduct bread = save(MerchantProduct.builder().merchant(store).name("Pandesal").description("d").price(5.0).inStock(true).build());
        em.flush();
        as(ana);
        assertEquals(1, orders.merchantOrders(0, 20, store.getId()).getTotalElements());
        assertEquals(0, orders.merchantOrders(0, 20, null).getTotalElements()); // older apps: own store only
        refused(() -> orders.merchantOrders(0, 20, otherStore.getId()));
        refused(() -> orders.confirm(other.getId()));
        assertEquals(MerchantOrderStatus.SEARCHING_RIDER, orders.confirm(mine.getId()).getStatus());
        merchants.setStock(store.getId(), bread.getId(), Map.of("inStock", false));
        assertNull(orders.get(mine.getId()).getMerchantGcashNumber());
        routes.route(mine.getId());
        assertEquals(List.of("Marked Pandesal out of stock", "Accepted order #" + mine.getId()),
            actions.findTop50ByKindAndBusinessIdOrderByIdDesc(BusinessKind.MERCHANT, store.getId()).stream().map(StaffAction::getAction).toList());

        // prices, details, products and the store itself stay with the owner
        refused(() -> merchants.deleteProduct(store.getId(), bread.getId()));
        refused(() -> merchants.delete(store.getId()));
        refused(() -> staff.list(BusinessKind.MERCHANT, store.getId()));

        staff.remove(row.getId());
        em.flush();
        MerchantOrder next = order(store, MerchantOrderStatus.PENDING_MERCHANT);
        refused(() -> orders.confirm(next.getId()));
        assertThrows(ResponseStatusException.class, () -> orders.get(next.getId()));
    }

    @Test
    void paymentsStayWithTheOwnerUntilTheSwitchIsOn() {
        BusinessStaff atStore = hire(BusinessKind.MERCHANT, store.getId(), ana), atInn = hire(BusinessKind.PROPERTY, inn.getId(), ana);
        MerchantOrder o = order(store, MerchantOrderStatus.PENDING_PAYMENT);
        o.setPaymentSubmittedAt(ManilaTime.now()); o.setReferenceNumber("REF1");
        StayBooking b = stay(StayStatus.AWAITING_PAYMENT);
        b.setPaymentSubmittedAt(ManilaTime.now());
        em.flush();
        as(ana);
        assertEquals("REF1", orders.get(o.getId()).getReferenceNumber()); // seen, not confirmed
        refused(() -> orders.confirmPayment(o.getId()));
        refused(() -> orders.notReceived(o.getId()));
        refused(() -> stays.downpaymentReceived(b.getId()));
        refused(() -> stays.downpaymentNotReceived(b.getId()));
        atStore.setCanConfirmPayments(true); atInn.setCanConfirmPayments(true);
        em.flush();
        assertEquals(MerchantOrderStatus.PREPARING, orders.confirmPayment(o.getId()).getStatus());
        assertEquals(StayStatus.CONFIRMED, stays.downpaymentReceived(b.getId()).getStatus());
    }

    @Test
    void staffCannotEditWhatTheOwnerSells() {
        hire(BusinessKind.MERCHANT, store.getId(), ana);
        hire(BusinessKind.SERVICE, cleaner.getId(), ana);
        hire(BusinessKind.PROPERTY, inn.getId(), ana);
        StayBooking unpaid = stay(StayStatus.AWAITING_PAYMENT);
        as(ana);
        refused(() -> merchants.update(store.getId(), new UpdateMerchantRequest()));
        refused(() -> merchants.addProduct(store.getId(), new MerchantProductRequest()));
        refused(() -> merchants.updateProduct(store.getId(), 1L, new MerchantProductRequest()));
        refused(() -> properties.update(inn.getId(), new UpdatePropertyRequest()));
        refused(() -> properties.addRoom(inn.getId(), new RoomTypeRequest()));
        refused(() -> properties.updateRoom(inn.getId(), room.getId(), new RoomTypeRequest()));
        refused(() -> providers.update(cleaner.getId(), new UpdateServiceProviderRequest()));
        refused(() -> providers.addPackage(cleaner.getId(), new ServicePackageRequest()));
        refused(() -> providers.updatePackage(cleaner.getId(), 1L, new ServicePackageRequest()));
        refused(() -> providers.setActive(cleaner.getId(), 1L, Map.of("isActive", false)));
        refused(() -> stays.cancel(unpaid.getId(), null));
    }

    @Test
    void innStaffSeeOpenStaysFirst() {
        hire(BusinessKind.PROPERTY, inn.getId(), ana);
        StayBooking old = stay(StayStatus.COMPLETED), newer = stay(StayStatus.COMPLETED), late = stay(StayStatus.CONFIRMED), soon = stay(StayStatus.PENDING);
        int[] days = {-9, -5, 7, 3};
        List<StayBooking> all = List.of(old, newer, late, soon);
        for (int i = 0; i < 4; i++) { all.get(i).setCheckIn(ManilaTime.today().plusDays(days[i])); all.get(i).setCheckOut(ManilaTime.today().plusDays(days[i] + 1)); }
        em.flush();
        as(ana);
        assertEquals(List.of(soon.getId(), late.getId(), newer.getId(), old.getId()), stays.forProperty(inn.getId()).stream().map(StayBookingDTO::getId).toList());
    }

    @Test
    void innStaffAnswerRequestsAndBlockDatesButDoNotTouchPrices() {
        hire(BusinessKind.PROPERTY, inn.getId(), ana);
        StayBooking a = stay(StayStatus.PENDING), priced = stay(StayStatus.PENDING);
        priced.setCounterParty(StayCounterParty.GUEST); priced.setCounterTotal(100.0); priced.setNegotiable(true);
        em.flush();
        as(ana);
        assertEquals(2, stays.forProperty(inn.getId()).size());
        assertEquals(StayStatus.CONFIRMED, stays.confirm(a.getId()).getStatus());
        assertNull(stays.get(a.getId()).getHostGcashNumber());
        refused(() -> stays.confirm(priced.getId()));
        refused(() -> stays.acceptCounter(priced.getId(), null));
        refused(() -> stays.cancel(a.getId(), null));
        refused(() -> properties.deleteRoom(inn.getId(), room.getId()));
        refused(() -> properties.delete(inn.getId()));
        RoomBlockRequest r = new RoomBlockRequest();
        r.setStartDate(ManilaTime.today().plusDays(5)); r.setEndDate(ManilaTime.today().plusDays(6)); r.setUnits(1);
        Long block = properties.createBlock(inn.getId(), room.getId(), r).getId();
        properties.deleteBlock(inn.getId(), room.getId(), block);
        // Refused actions roll their record back on their own; this test's outer transaction keeps them, so look for the done ones.
        assertTrue(actions.findTop50ByKindAndBusinessIdOrderByIdDesc(BusinessKind.PROPERTY, inn.getId()).stream().map(StaffAction::getAction).toList()
            .containsAll(List.of("Accepted stay #" + a.getId(), "Blocked Single, " + r.getStartDate() + " to " + r.getEndDate(),
                "Unblocked Single, " + r.getStartDate() + " to " + r.getEndDate())));
        // staff do not count as the guest's other side when they are the guest
        as(customer);
        hire(BusinessKind.PROPERTY, inn.getId(), customer);
        StayBooking own = stay(StayStatus.PENDING);
        refused(() -> stays.confirm(own.getId()));
    }

    @Test
    void serviceStaffSeeOnlyTheBusinessBookingsWithoutTheOwnersGcash() {
        hire(BusinessKind.SERVICE, cleaner.getId(), ana);
        Application request = booking();
        JobPost personal = save(JobPost.builder().title("Personal gig").description("d").category(JobCategory.CLEANING).compensationType(CompensationType.FIXED)
            .amount(1.0).barangay("B").city("C").timing(JobTiming.values()[0]).poster(customer).status(JobStatus.OPEN).build());
        Application own = save(Application.builder().job(personal).applicant(owner).status(ApplicationStatus.INVITED).build());
        em.flush();
        as(ana);
        assertEquals(List.of(request.getId()), applications.byProvider(cleaner.getId()).stream().map(ApplicationDTO::getId).toList());
        refused(() -> applications.respondInvitation(own.getId(), Map.of("response", "accept")));
        request.getJob().setLocationLat(14.0); request.getJob().setLocationLng(121.0); em.flush();
        assertNull(jobs.get(request.getJob().getId()).getLocation(), "not before the booking is accepted");
        ApplicationDTO accepted = applications.respondInvitation(request.getId(), Map.of("response", "accept"));
        assertNotNull(jobs.get(request.getJob().getId()).getLocation(), "staff need to find the place");
        assertEquals(ApplicationStatus.ACCEPTED, accepted.getStatus());
        assertNull(accepted.getApplicantContact());
        assertNull(applications.byProvider(cleaner.getId()).get(0).getApplicantContact());
        assertEquals("Clean", jobs.get(request.getJob().getId()).getTitle());
        refused(() -> applications.cancel(request.getId(), null));
        as(customer);
        String pin = codes.show(ArrivalCode.Kind.GIG, request.getJob().getId());
        as(ana);
        codes.check(ArrivalCode.Kind.GIG, request.getJob().getId(), pin);
        codes.arrive(request.getJob().getId());
        assertNotNull(jobs.complete(request.getJob().getId(), null).getWorkerDoneAt()); // the client has 24 hours to object
        assertEquals(3, actions.findTop50ByKindAndBusinessIdOrderByIdDesc(BusinessKind.SERVICE, cleaner.getId()).size());
    }

    @Test
    void staffChatWithTheCustomerInTheOwnersName() {
        hire(BusinessKind.SERVICE, cleaner.getId(), ana);
        Application a = booking();
        a.setStatus(ApplicationStatus.ACCEPTED);
        em.flush();
        SendMessageRequest m = new SendMessageRequest();
        m.setBody("On our way");
        as(ana);
        assertEquals(ana.getId(), chat.send(a.getId(), m).getSenderId());
        assertEquals(ana.getId(), chat.messages(a.getId(), null).get(0).getSenderId()); // own side
        ChatThreadDTO t = chat.threads().stream().filter(x -> x.getId().equals(a.getId())).findFirst().orElseThrow();
        assertEquals(customer.getId(), t.getOtherUser().getId());
        assertEquals(Boolean.TRUE, t.getAsStaff());
        assertEquals(Boolean.TRUE, chat.thread(a.getId()).getAsStaff());
        assertEquals(0, t.getUnreadCount());
        as(customer);
        assertEquals(owner.getId(), chat.messages(a.getId(), null).get(0).getSenderId());
        assertEquals(1, chat.thread(a.getId()).getUnreadCount());
        as(ana);
        chat.markAsRead(a.getId(), Map.of("lastReadId", Long.MAX_VALUE));
        as(customer);
        assertEquals(1, chat.thread(a.getId()).getUnreadCount()); // staff opening the chat does not read it for the customer
        as(owner);
        assertNull(chat.thread(a.getId()).getAsStaff());
        assertEquals(owner.getId(), chat.messages(a.getId(), null).get(0).getSenderId());
        as(user("Stranger"));
        refused(() -> chat.messages(a.getId(), null));
    }

    @Test
    void storeStaffChatToo() {
        hire(BusinessKind.MERCHANT, store.getId(), ana);
        MerchantOrder o = order(store, MerchantOrderStatus.PENDING_MERCHANT);
        long thread = ChatNotificationService.storeThreadId(o.getId());
        SendMessageRequest m = new SendMessageRequest();
        m.setBody("Is it fresh?");
        as(customer);
        assertEquals(thread, orders.get(o.getId()).getStoreChatThreadId());
        chat.send(thread, m);
        for (User u : List.of(ana, owner)) {
            as(u);
            ChatThreadDTO t = chat.threads().stream().filter(x -> x.getId().equals(thread)).findFirst().orElseThrow();
            assertEquals(customer.getId(), t.getOtherUser().getId());
            assertEquals(1, t.getUnreadCount());
        }
        as(ana);
        chat.send(thread, m);
        as(customer);
        assertEquals(owner.getId(), chat.messages(thread, null).get(1).getSenderId());
        as(user("Stranger"));
        refused(() -> chat.messages(thread, null));
    }

    @Test
    void innStaffChatToo() {
        hire(BusinessKind.PROPERTY, inn.getId(), ana);
        long thread = ChatNotificationService.stayThreadId(stay(StayStatus.CONFIRMED).getId());
        SendMessageRequest m = new SendMessageRequest();
        m.setBody("Welcome");
        as(ana);
        chat.send(thread, m);
        assertTrue(chat.threads().stream().anyMatch(x -> x.getId().equals(thread) && x.getOtherUser().getId().equals(customer.getId())));
        as(customer);
        assertEquals(owner.getId(), chat.messages(thread, null).get(0).getSenderId());
    }

    @Test
    void staffHearAboutNewWorkAndCannotBeCustomerOrRider() {
        hire(BusinessKind.MERCHANT, store.getId(), ana);
        hire(BusinessKind.PROPERTY, inn.getId(), ana);
        MerchantOrder o = order(store, MerchantOrderStatus.PENDING_MERCHANT);
        as(customer);
        orders.cancelByClient(o.getId());
        em.flush();
        assertTrue(notifications.existsByUserIdAndEventKey(ana.getId(), "order-cancelled:" + o.getId()));
        for (BusinessKind k : List.of(BusinessKind.MERCHANT, BusinessKind.PROPERTY)) {
            Long id = k == BusinessKind.MERCHANT ? store.getId() : inn.getId();
            assertThrows(ResponseStatusException.class, () -> staff.refuseOwnWorkplace(k, id, ana));
        }
    }

    @Test
    void storeStaffShowThePickupCode() {
        hire(BusinessKind.MERCHANT, store.getId(), ana);
        MerchantOrder o = order(store, MerchantOrderStatus.READY_FOR_PICKUP);
        as(ana);
        assertEquals(4, codes.show(ArrivalCode.Kind.PICKUP, o.getId()).length());
        as(user("Stranger"));
        assertThrows(ResponseStatusException.class, () -> codes.show(ArrivalCode.Kind.PICKUP, o.getId()));
    }

    @Test
    void ownerFindsAnAccountWhateverTheCaseOfTheEmail() {
        as(owner);
        BusinessStaffService.StaffRow row = staff.add(BusinessKind.MERCHANT, store.getId(), ana.getEmail().toUpperCase());
        as(ana);
        assertEquals("Bakery", staff.mine().get(0).name());
        refused(() -> orders.merchantOrders(0, 20, store.getId())); // not until accepted
        staff.accept(row.id());
        orders.merchantOrders(0, 20, store.getId());
        as(owner);
        merchants.delete(store.getId());
        em.flush();
        assertTrue(staffRows.findByUserIdOrderById(ana.getId()).isEmpty()); // gone with the business
    }
}
