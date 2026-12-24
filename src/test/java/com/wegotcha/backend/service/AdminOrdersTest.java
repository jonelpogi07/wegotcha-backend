package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.MerchantOrderRepository;
import com.wegotcha.backend.repository.ReportRepository;
import com.wegotcha.backend.support.LocalDbTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The admin order list and the waiting counts, against a real database. */
class AdminOrdersTest extends LocalDbTest {
    private static final LocalDateTime DAY = LocalDateTime.of(2027, 1, 5, 9, 0);

    @Autowired MerchantOrderRepository orders;
    @Autowired ReportRepository reports;
    @Autowired com.wegotcha.backend.repository.MerchantRepository merchants;
    @Autowired TestEntityManager db;
    private int emails;

    @Test
    void searchFindsByNumberStoreAndCustomer() {
        MerchantOrder bakery = order("Anupul Bakery", "Nicole", "Reyes");
        MerchantOrder grill = order("Tagum Grill", "Ron", null);
        assertEquals(List.of(bakery), found("bakery"));
        assertEquals(List.of(bakery), found("nicole rey"));
        assertEquals(List.of(grill), found("RON"));
        assertEquals(List.of(grill), found("#" + grill.getId()));
        assertEquals(List.of(grill), found(" " + grill.getId() + " "));
        assertEquals(2, found("").size());
        assertEquals(2, found(null).size());
    }

    @Test
    void aPercentSignInTheSearchIsPlainText() {
        order("Anupul Bakery", "Nicole", "Reyes");
        assertEquals(0, found("%").size());
        assertEquals(0, found("_").size());
        MerchantOrder sale = order("50% Off Store", "Ron", "Cruz");
        assertEquals(List.of(sale), found("50%"));
    }

    @Test
    void newestComesFirstAndFiltersNarrow() {
        MerchantOrder old = order("A", "X", "Y");
        MerchantOrder fresh = order("B", "X", "Y");
        fresh.setCreatedAt(DAY.plusDays(2));
        fresh.setStatus(MerchantOrderStatus.DELIVERED);
        db.flush();
        assertEquals(List.of(fresh, old), found(null));
        assertEquals(List.of(fresh), page(MerchantOrderStatus.DELIVERED, null, null));
        assertEquals(List.of(fresh), page(null, DAY.plusDays(1), null));
        assertEquals(List.of(old), page(null, null, DAY.plusDays(1)));
    }

    @Test
    void anOrderFlaggedAndUnpaidCountsOnce() {
        MerchantOrder o = unpaid();
        o.setFlaggedAt(DAY);
        o.setRiderFeeReportedAt(DAY);
        db.flush();
        assertEquals(1, orders.countToCheck());
    }

    @Test
    void aNormalUnpaidFeeIsNotWaitingYet() {
        MerchantOrder o = unpaid();
        db.flush();
        assertEquals(0, orders.countToCheck());
        o.setRiderFeeUnpaidFlaggedAt(DAY);
        db.flush();
        assertEquals(1, orders.countToCheck());
        o.setRiderFeePaidAt(DAY);
        db.flush();
        assertEquals(0, orders.countToCheck());
    }

    @Test
    void anAppealedReportIsCountedOnce() {
        Report r = report(ReportType.GIG_REPORT, ReportStatus.APPEALED);
        db.persist(Appeal.builder().report(r).status(AppealStatus.PENDING).build());
        assertEquals(1, reports.countWaitingDisputes());
        assertEquals(0, reports.countWaitingComplaints());
    }

    @Test
    void anAppealAlreadyDecidedIsNotWaiting() {
        Report r = report(ReportType.GIG_REPORT, ReportStatus.APPEALED);
        db.persist(Appeal.builder().report(r).status(AppealStatus.REJECTED).build());
        assertEquals(0, reports.countWaitingDisputes());
    }

    @Test
    void aReportWithNoTypeIsADispute() {
        report(null, ReportStatus.PENDING);
        report(ReportType.CHAT_REPORT, ReportStatus.PENDING);
        report(ReportType.USER_REPORT, ReportStatus.PENDING);
        report(ReportType.LISTING_REPORT, ReportStatus.PENDING);
        report(ReportType.LISTING_REPORT, ReportStatus.RESOLVED);
        assertEquals(2, reports.countWaitingDisputes());
        assertEquals(2, reports.countWaitingComplaints());
    }

    @Test
    void justFlaggedOrdersAreFoundForTheAlert() {
        MerchantOrder unconfirmed = order("A", "X", "Y");
        unconfirmed.setStatus(MerchantOrderStatus.PENDING_PAYMENT);
        unconfirmed.setPaymentSubmittedAt(DAY);
        MerchantOrder stuck = order("B", "X", "Y");
        stuck.setStatus(MerchantOrderStatus.PREPARING);
        stuck.setStatusChangedAt(DAY);
        db.flush();
        LocalDateTime now = LocalDateTime.of(2027, 1, 6, 9, 0, 0, 123_456_000);
        assertEquals(1, orders.flagUnconfirmed(now, now, "RIDER_NOT_CONFIRMING"));
        assertEquals(1, orders.flagStale(now, now, "RIDER_STALE"));
        assertEquals(List.of(unconfirmed.getId()), orders.findByFlagReasonAndFlaggedAt("RIDER_NOT_CONFIRMING", now).stream().map(MerchantOrder::getId).toList());
        assertEquals(List.of(stuck.getId()), orders.findByFlagReasonAndFlaggedAt("RIDER_STALE", now).stream().map(MerchantOrder::getId).toList());
        assertEquals(0, orders.flagStale(now, now.plusMinutes(1), "RIDER_STALE"));
    }

    @Test
    void aSuspendedListingIsNotWaitingForReview() {
        db.persist(Merchant.builder().name("New").barangay("").city("").owner(user("A", "B")).isVerified(false).isActive(true).build());
        db.persist(Merchant.builder().name("Fake").barangay("").city("").owner(user("C", "D")).isVerified(false).isActive(false).build());
        db.flush();
        assertEquals(1, merchants.countByIsVerifiedFalseAndIsActiveTrue());
    }

    private List<MerchantOrder> found(String q) {
        return orders.adminSearch(q, null, null, null, PageRequest.of(0, 20)).getContent();
    }

    private List<MerchantOrder> page(MerchantOrderStatus status, LocalDateTime from, LocalDateTime to) {
        return orders.adminSearch("", status, from, to, PageRequest.of(0, 20)).getContent();
    }

    private User user(String first, String last) {
        return db.persist(User.builder().email("u" + ++emails + "@example.com").password("x").firstName(first).lastName(last).build());
    }

    private MerchantOrder order(String store, String first, String last) {
        Merchant m = db.persist(Merchant.builder().name(store).barangay("").city("").owner(user("Owner", "O")).build());
        MerchantOrder o = db.persist(MerchantOrder.builder().merchant(m).client(user(first, last)).createdAt(DAY).build());
        db.flush();
        return o;
    }

    private MerchantOrder unpaid() {
        MerchantOrder o = order("Store", "Cy", "Client");
        o.setPaymentMethod(RiderPaymentMethod.ONLINE_PAYMENT);
        o.setStatus(MerchantOrderStatus.PICKED_UP);
        return o;
    }

    private Report report(ReportType type, ReportStatus status) {
        return db.persist(Report.builder().type(type).status(status).reportedAt(DAY).build());
    }
}
