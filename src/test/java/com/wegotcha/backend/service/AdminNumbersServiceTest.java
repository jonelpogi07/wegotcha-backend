package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminNumbersDTO;
import com.wegotcha.backend.support.LocalDbTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@Import(AdminNumbersService.class)
class AdminNumbersServiceTest extends LocalDbTest {
    private static final LocalDate JAN1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate JAN31 = LocalDate.of(2027, 1, 31);
    private static final LocalDateTime LONG_AGO = LocalDateTime.of(2026, 1, 1, 8, 0);

    @Autowired AdminNumbersService service;
    @Autowired TestEntityManager db;
    @MockBean SystemSettingsService settings;

    private int emails;

    @org.junit.jupiter.api.BeforeEach
    void noCountFrom() {
        countFrom(null);
    }

    @Test
    void aGigFinishedLateAtNightCountsOnThatManilaDay() {
        gig(GigSourceType.STANDARD, 800, at(5, 23, 30));
        var n = january();
        assertEquals(List.of(LocalDate.of(2027, 1, 5)), n.days().stream().map(AdminNumbersDTO.Day::day).toList());
        assertEquals(1, n.days().get(0).gigs());
    }

    @Test
    void theFirstAndLastDayAreIncluded() {
        gig(GigSourceType.STANDARD, 1, LocalDateTime.of(2026, 12, 31, 23, 59, 59));
        gig(GigSourceType.STANDARD, 10, at(1, 0, 0));
        gig(GigSourceType.STANDARD, 100, at(31, 23, 59));
        gig(GigSourceType.STANDARD, 1000, LocalDateTime.of(2027, 2, 1, 0, 0));
        assertEquals(110, sum(january(), AdminNumbersDTO.Day::value));
    }

    @Test
    void eachTypeOfWorkGoesInItsOwnColumnWithoutServiceOrDeliveryFees() {
        gig(GigSourceType.STANDARD, 800, at(5, 9, 0));
        gig(GigSourceType.SERVICE, 500, at(5, 9, 0)).setPlatformFee(50.0);
        order(MerchantOrderStatus.DELIVERED, at(5, 9, 0));
        stay(StayStatus.COMPLETED, at(5, 9, 0));
        var day = january().days().get(0);
        assertEquals(List.of(1L, 1L, 1L, 1L), List.of(day.gigs(), day.services(), day.orders(), day.stays()));
        assertEquals(4445, day.value());
        assertEquals(49, day.deliveryFees());
    }

    @Test
    void aGigWithNoSourceSavedIsStillAGig() {
        JobPost j = gig(GigSourceType.STANDARD, 800, at(5, 9, 0));
        db.flush();
        db.getEntityManager().createNativeQuery("UPDATE job_posts SET source_type = NULL WHERE id = " + j.getId()).executeUpdate();
        assertEquals(1, sum(january(), AdminNumbersDTO.Day::gigs));
    }

    @Test
    void aPartlyPaidFeeCountsOnlyWhatWasTaken() {
        ledger(TransactionType.COMPLETION_DEDUCTION_GIGSTER_BOOKING, -10);
        ledger(TransactionType.COMPLETION_DEDUCTION_STAY, -5);
        ledger(TransactionType.COMPLETION_DEDUCTION_MERCHANT, 0);
        assertEquals(15, sum(january(), AdminNumbersDTO.Day::feesGc));
    }

    @Test
    void welcomeCoinsAndAdminChangesAreNotFees() {
        ledger(TransactionType.SIGNUP_BONUS, 50);
        ledger(TransactionType.ADMIN_ADJUSTMENT, -20);
        assertEquals(0, sum(january(), AdminNumbersDTO.Day::feesGc));
    }

    @Test
    void onlyApprovedTopUpsAreMoneyOnTheDayTheyWereApproved() {
        topup(TopupStatus.APPROVED, 100);
        topup(TopupStatus.PENDING, 200);
        topup(TopupStatus.REJECTED, 300);
        var n = january();
        assertEquals(100, sum(n, AdminNumbersDTO.Day::moneyPhp));
        assertEquals(LocalDate.of(2027, 1, 20), n.days().get(0).day());
    }

    @Test
    void adminsAndDeletedAccountsAreNotUsers() {
        user(at(3, 8, 0));
        user(at(3, 8, 0)).setRole(Role.ADMIN);
        user(at(3, 8, 0)).setEmail("deleted-9@deleted.invalid");
        var n = january();
        assertEquals(1, n.totalUsers());
        assertEquals(1, sum(n, AdminNumbersDTO.Day::newUsers));
    }

    @Test
    void someoneWhoJoinedEarlierIsInTheTotalButNotNew() {
        user(LONG_AGO);
        user(LocalDateTime.of(2027, 2, 1, 0, 0));
        var n = january();
        assertEquals(1, n.totalUsers());
        assertEquals(0, sum(n, AdminNumbersDTO.Day::newUsers));
    }

    @Test
    void onePersonWithManyActionsIsCountedOnce() {
        User ana = user(LONG_AGO);
        User admin = user(LONG_AGO);
        admin.setRole(Role.ADMIN);
        for (User poster : List.of(ana, ana, admin)) {
            db.persist(JobPost.builder().title("t").poster(poster).amount(1.0).createdAt(at(4, 8, 0)).build());
        }
        db.persist(MerchantOrder.builder().merchant(store()).client(ana).createdAt(at(4, 8, 0))
            .status(MerchantOrderStatus.PENDING_MERCHANT).build());
        assertEquals(1, january().peopleWhoUsedIt());
    }

    @Test
    void aFinishedGigWithNoTimeIsLeftOut() {
        gig(GigSourceType.STANDARD, 800, null);
        assertTrue(january().days().isEmpty());
    }

    @Test
    void cancelledDeclinedExpiredAndNoShowEndWithoutCompleting() {
        db.persist(JobPost.builder().title("t").poster(user(LONG_AGO)).amount(1.0).createdAt(LONG_AGO)
            .status(JobStatus.CANCELLED).cancelledAt(at(6, 8, 0)).build());
        order(MerchantOrderStatus.CANCELLED, at(6, 8, 0));
        order(MerchantOrderStatus.REJECTED_BY_MERCHANT, at(6, 8, 0));
        order(MerchantOrderStatus.EXPIRED, at(6, 8, 0));
        order(MerchantOrderStatus.PREPARING, at(6, 8, 0));
        stay(StayStatus.CANCELLED, at(6, 8, 0));
        stay(StayStatus.NO_SHOW, at(6, 8, 0));
        stay(StayStatus.CONFIRMED, at(6, 8, 0));
        var n = january();
        assertEquals(6, n.endedWithoutCompleting());
        assertTrue(n.days().isEmpty(), "none of it is completed work");
    }

    @Test
    void countFromHidesEarlierWorkButNotPartners() {
        gig(GigSourceType.STANDARD, 100, at(9, 23, 59));
        gig(GigSourceType.STANDARD, 800, at(10, 0, 0));
        store();
        countFrom(LocalDate.of(2027, 1, 10));
        var n = january();
        assertEquals(800, sum(n, AdminNumbersDTO.Day::value));
        assertEquals(LocalDate.of(2027, 1, 10), n.from());
        assertEquals(0, n.totalUsers());
        assertEquals(1, n.partners().stores());
    }

    @Test
    void peopleWhoUsedItIsNeverMoreThanTotalUsers() {
        for (User poster : List.of(user(LONG_AGO), user(at(12, 8, 0)))) {
            db.persist(JobPost.builder().title("t").poster(poster).amount(1.0).createdAt(at(13, 8, 0)).build());
        }
        countFrom(LocalDate.of(2027, 1, 10));
        assertEquals(1, january().totalUsers());
        assertEquals(1, january().peopleWhoUsedIt());
    }

    @Test
    void aLaunchDateInTheFutureGivesZerosNotAnError() {
        gig(GigSourceType.STANDARD, 800, at(5, 9, 0));
        countFrom(LocalDate.of(2027, 6, 1));
        var n = january();
        assertTrue(n.days().isEmpty());
        assertEquals(0, n.totalUsers());
    }

    @Test
    void anEmptyPeriodIsAllZeros() {
        var n = january();
        assertTrue(n.days().isEmpty());
        assertTrue(n.areas().isEmpty());
        assertNull(n.averageRating());
        assertEquals(0, n.ratingCount() + n.totalUsers() + n.peopleWhoUsedIt() + n.endedWithoutCompleting());
    }

    @Test
    void allTimeStartsAtTheFirstDayWithSomething() {
        gig(GigSourceType.STANDARD, 800, at(5, 9, 0));
        db.persist(Review.builder().rating(4).workType(Review.WorkType.STANDARD).workId(1L).createdAt(at(6, 9, 0)).build());
        db.persist(Review.builder().rating(5).workType(Review.WorkType.STANDARD).workId(2L).createdAt(at(6, 9, 0)).build());
        var n = service.numbers(null, JAN31);
        assertEquals(LONG_AGO.toLocalDate(), n.from(), "the poster joined then");
        assertEquals(4.5, n.averageRating());
        assertEquals(2, n.ratingCount());
    }

    @Test
    void onlyApprovedAndActivePartnersCount() {
        store();
        store().setIsVerified(false);
        store().setIsActive(false);
        db.persist(PartnerRider.builder().vehicleType(RiderVehicleType.values()[0]).validIdUrl("x").user(user(LONG_AGO)).status(PartnerRiderStatus.APPROVED).build());
        db.persist(PartnerRider.builder().vehicleType(RiderVehicleType.values()[0]).validIdUrl("x").user(user(LONG_AGO)).status(PartnerRiderStatus.PENDING_ADMIN).build());
        var p = january().partners();
        assertEquals(1, p.stores());
        assertEquals(1, p.riders());
    }

    @Test
    void sameBarangayWrittenDifferentlyIsOneArea() {
        for (int i = 0; i < 2; i++) {
            User a = user(LONG_AGO);
            a.setBarangay("Poblacion");
            a.setCity("Tagum City, Davao del Norte");
        }
        User b = user(LONG_AGO);
        b.setBarangay(" poblacion ");
        b.setCity(" tagum city, davao del norte");
        user(LONG_AGO);
        var areas = january().areas();
        assertEquals(2, areas.size());
        assertEquals(new AdminNumbersDTO.Area("Poblacion", "Tagum City, Davao del Norte", 3, 0), areas.get(0));
        assertEquals(new AdminNumbersDTO.Area("Not set yet", "", 1, 0), areas.get(1));
    }

    @Test
    void sameNamedTownsInTwoProvincesAreTwoAreas() {
        for (String city : new String[]{"San Jose, Batangas", "San Jose, Batangas", "San Jose, Nueva Ecija"}) {
            User u = user(LONG_AGO);
            u.setBarangay("Santo Niño");
            u.setCity(city);
        }
        assertEquals(java.util.List.of(new AdminNumbersDTO.Area("Santo Niño", "San Jose, Batangas", 2, 0),
            new AdminNumbersDTO.Area("Santo Niño", "San Jose, Nueva Ecija", 1, 0)), january().areas());
    }

    @Test
    void finishedWorkIsCountedWhereTheCustomerLives() {
        JobPost j = gig(GigSourceType.STANDARD, 800, at(5, 9, 0));
        j.getPoster().setBarangay("Magugpo");
        j.getPoster().setCity("Tagum City");
        var area = january().areas().stream().filter(x -> x.barangay().equals("Magugpo")).findFirst().orElseThrow();
        assertEquals(1, area.completed());
    }

    @Test
    void aBackwardsPeriodIsRefused() {
        var e = assertThrows(ResponseStatusException.class, () -> service.numbers(JAN31, JAN1));
        assertEquals(400, e.getStatusCode().value());
    }

    // ---------- made-up data ----------

    private AdminNumbersDTO january() {
        return service.numbers(JAN1, JAN31);
    }

    private static double sum(AdminNumbersDTO n, java.util.function.ToDoubleFunction<AdminNumbersDTO.Day> f) {
        return n.days().stream().mapToDouble(f).sum();
    }

    private static LocalDateTime at(int day, int hour, int minute) {
        return LocalDateTime.of(2027, 1, day, hour, minute);
    }

    private void countFrom(LocalDate day) {
        when(settings.getOrCreate()).thenReturn(SystemSettings.builder().countFrom(day).build());
    }

    private User user(LocalDateTime joined) {
        return db.persist(User.builder().email("u" + ++emails + "@example.com").password("x").firstName("Test").createdAt(joined).build());
    }

    private Merchant store() {
        return db.persist(Merchant.builder().name("Store").barangay("").city("").owner(user(LONG_AGO)).isVerified(true).isActive(true).build());
    }

    private JobPost gig(GigSourceType source, double amount, LocalDateTime completedAt) {
        return db.persist(JobPost.builder().title("t").poster(user(LONG_AGO)).sourceType(source).amount(amount)
            .createdAt(LONG_AGO).status(JobStatus.COMPLETED).completedAt(completedAt).build());
    }

    private void order(MerchantOrderStatus status, LocalDateTime when) {
        db.persist(MerchantOrder.builder().merchant(store()).client(user(LONG_AGO)).status(status).createdAt(LONG_AGO)
            .statusChangedAt(when).deliveredAt(status == MerchantOrderStatus.DELIVERED ? when : null)
            .itemSubtotal(245.0).serviceFee(25.0).deliveryFee(49).build());
    }

    private void stay(StayStatus status, LocalDateTime when) {
        Property p = db.persist(Property.builder().name("Inn").type(PropertyType.values()[0]).barangay("").city("").owner(user(LONG_AGO)).build());
        RoomType room = db.persist(RoomType.builder().property(p).name("Room").pricePerNight(1450.0).maxGuests(2).unitCount(1).build());
        db.persist(StayBooking.builder().property(p).roomType(room).guest(user(LONG_AGO)).status(status).createdAt(LONG_AGO)
            .quantity(1).guests(1).paymentMethod(PaymentMethod.CASH).checkIn(JAN1).checkOut(JAN31).totalPrice(2900.0).serviceFee(290.0).updatedAt(when)
            .completedAt(status == StayStatus.COMPLETED ? when : null)
            .cancelledAt(status == StayStatus.CANCELLED ? when : null).build());
    }

    private void ledger(TransactionType type, int amount) {
        db.persist(GigCoinTransaction.builder().user(user(LONG_AGO)).type(type).amount(amount).balanceAfter(0)
            .createdAt(at(8, 8, 0)).build());
    }

    private void topup(TopupStatus status, int php) {
        db.persist(GigcoinTopupRequest.builder().user(user(LONG_AGO)).gigcoinsAmount(php).amountPhp(php)
            .referenceNumber("test" + php).proofUrl("x").status(status)
            .reviewedAt(status == TopupStatus.PENDING ? null : at(20, 8, 0)).build());
    }
}
