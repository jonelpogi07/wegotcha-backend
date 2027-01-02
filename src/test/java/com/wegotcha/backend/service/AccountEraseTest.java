package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.PhotoUploadRepository;
import com.wegotcha.backend.repository.UserRepository;
import com.wegotcha.backend.security.JwtService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** What is left of a deleted account after 30 days, on a real database. No test transaction: each step commits. */
@SpringBootTest
@AutoConfigureMockMvc
class AccountEraseTest {
    @Autowired AccountDeletionService accounts;
    @Autowired AccountEraseService erase;
    @Autowired UserRepository users;
    @Autowired PhotoUploadRepository uploads;
    @Autowired PasswordEncoder encoder;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc http;
    @Autowired JwtService jwt;
    @Autowired StrikeService strikes;
    @Autowired ChatNotificationService chatNotices;
    @MockBean CloudinaryService cloudinary;

    /** In every text of theirs that must go. */
    private String gone;
    private User me, other;
    private final List<String> myPhotos = new ArrayList<>();

    @BeforeEach
    void start() {
        uploads.deleteAll();
        gone = "gone" + UUID.randomUUID().toString().replace("-", "");
        me = user();
        other = user();
    }

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@erase.test").password(encoder.encode("pw")).firstName("A").lastName("B")
            .role(Role.USER).gigCoins(0).build());
    }

    private <T> T save(T row) { return tx.execute(s -> { em.persist(row); return row; }); }

    private static String link(String folder) {
        return "https://res.cloudinary.com/" + UploadUrl.configuredCloudName() + "/image/upload/v1/gig-marketplace/" + folder + "/" + UUID.randomUUID() + ".jpg";
    }

    private String mine(String folder) { String url = link(folder); myPhotos.add(url); return url; }

    private static String publicId(String url) { return url.replaceAll(".*/v1/|\\.jpg$", ""); }

    private void delete(User who) { accounts.delete(users.findById(who.getId()).orElseThrow(), "pw", true); }

    private void daysLater(User who, int days) {
        db.update("UPDATE users SET deleted_at = ? WHERE id = ?", ManilaTime.now().minusDays(days), who.getId());
        erase.sweep();
    }

    private boolean erased(User who) { return users.findById(who.getId()).orElseThrow().getDataErasedAt() != null; }

    private String refusal(User who) {
        return assertThrows(ResponseStatusException.class, () -> delete(who)).getReason();
    }

    private Merchant store(User owner, String text, String photo) {
        return save(Merchant.builder().owner(owner).name("S" + text).tagline(text).bannerImage(photo).barangay(text).city(text).lat(15.1).lng(120.1).build());
    }

    private MerchantOrder order(User client, Merchant store, PartnerRider rider, MerchantOrderStatus status, String text) {
        return save(MerchantOrder.builder().client(client).merchant(store).rider(rider).status(status).barangay(text).city(text).landmark(text)
            .dropoffLat(15.2).dropoffLng(120.2).dropoffLabel(text).itemSubtotal(250.0).referenceNumber("REF-KEPT").proofUrl(link("order-proofs")).build());
    }

    private PartnerRider rider(User who, String text, String photo) {
        return save(PartnerRider.builder().user(who).status(PartnerRiderStatus.APPROVED).vehicleType(RiderVehicleType.MOTORCYCLE)
            .isAvailable(true).validIdUrl(photo).plateNumber(text.substring(0, Math.min(12, text.length()))).lastLat(15.3).lastLng(120.3).adminNote(text).build());
    }

    private Property stay(User owner, String text, String photo, String more) {
        return save(Property.builder().owner(owner).name("P" + text).type(PropertyType.values()[0]).description(text).thumbnailImage(photo)
            .photos(new ArrayList<>(List.of(more))).barangay(text).city(text).lat(15.1).lng(120.1).build());
    }

    private RoomType room(Property p, String text, String photo) {
        return save(RoomType.builder().property(p).name("R" + text).description(text).photos(new ArrayList<>(List.of(photo)))
            .pricePerNight(900.0).unitCount(1).maxGuests(2).build());
    }

    private StayBooking booking(User guest, Property p, RoomType r, User cancelledBy, String text) {
        return save(StayBooking.builder().guest(guest).property(p).roomType(r).quantity(1).guests(1).checkIn(LocalDate.of(2026, 11, 1))
            .checkOut(LocalDate.of(2026, 11, 2)).paymentMethod(PaymentMethod.CASH).totalPrice(900.0).status(StayStatus.CANCELLED)
            .cancelledBy(cancelledBy).cancelReason(text).build());
    }

    private Report report(User by, User about, ReportStatus status) {
        return save(Report.builder().reporter(by).targetUser(about).type(ReportType.USER_REPORT).reason("Other").note("note kept").status(status).build());
    }

    private Application application(JobPost job, User who, String text, String posterNote, String applicantNote) {
        Application a = Application.builder().job(job).applicant(who).pitch(text).quoteAmount(450.0).status(ApplicationStatus.REJECTED).build();
        a.propose(OfferEntry.Party.APPLICANT, 450, applicantNote);
        a.propose(OfferEntry.Party.POSTER, 400, posterNote);
        return save(a);
    }

    /** Every table row that holds this text, by table. */
    private Map<String, Long> find(String text) {
        Map<String, Long> out = new TreeMap<>();
        for (String t : db.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'", String.class)) {
            Long n = db.queryForObject("SELECT COUNT(*) FROM " + t + " x WHERE CAST(x AS text) LIKE ?", Long.class, "%" + text + "%");
            if (n != null && n > 0) out.put(t, n);
        }
        return out;
    }

    private String rows(String theirs) {
        StringBuilder out = new StringBuilder();
        for (String t : find(theirs).keySet()) {
            out.append(t).append(db.queryForList("SELECT CAST(x AS text) FROM " + t + " x WHERE CAST(x AS text) LIKE ? ORDER BY 1", String.class, "%" + theirs + "%")).append('\n');
        }
        return out.toString();
    }

    @Test
    void afterThirtyDaysNothingOfTheirsIsLeftAndNobodyElseLosesAnything() {
        String theirs = "theirs" + UUID.randomUUID().toString().replace("-", "");
        String face = mine("profiles"), qr = mine("rider-documents"), sharedWithOther = link("merchant-products"), chatPhotoReport = link("gigs");
        User admin = user();
        admin.setRole(Role.ADMIN);
        users.save(admin);
        other.setFirstName(theirs);
        users.save(other);
        me.setFirstName(gone); me.setProfileImage(face); me.setGcashQrUrl(qr); me.setBio(gone); me.setPhone("09" + System.nanoTime() % 1_000_000_000L);
        users.save(me);
        // theirs: a store, a service, work, a stay, a rider account
        Merchant store = store(me, gone, mine("merchants"));
        save(MerchantProduct.builder().merchant(store).name(gone).description(gone).image(mine("merchant-products")).price(10.0).build());
        save(MerchantProduct.builder().merchant(store).name(gone).image(sharedWithOther).price(10.0).build());
        ServiceProvider service = save(ServiceProvider.builder().owner(me).name(gone).bio(gone).thumbnailImage(mine("service-providers"))
            .category(ServiceCategory.CLEANING).barangay(gone).city(gone).lat(1.0).lng(1.0).responseTimeEstimate(gone).build());
        save(ServicePackage.builder().provider(service).name(gone).description(gone).image(mine("service-packages")).rate(5.0).build());
        save(GigsterService.builder().owner(me).name(gone).description(gone).image(mine("service-packages"))
            .photos(new ArrayList<>(List.of(mine("service-packages")))).rate(5.0).build());
        Property property = stay(me, gone, mine("service-providers"), mine("service-providers"));
        RoomType room = room(property, gone, mine("service-providers"));
        save(RoomBlock.builder().roomType(room).startDate(LocalDate.of(2026, 11, 5)).endDate(LocalDate.of(2026, 11, 6)).units(1).note(gone).build());
        PartnerRider myRider = rider(me, gone, mine("rider-documents"));
        // theirs: a gig with talks, a review, messages, an order and a cancelled stay at someone else's
        JobPost myGig = save(JobPost.builder().title("Title kept").description(gone).landmark(gone).barangay(gone).city(gone).locationLat(1.0).locationLng(1.0)
            .status(JobStatus.COMPLETED).poster(me).amount(500.0).images(new ArrayList<>(List.of(mine("gigs")))).build());
        Application toMe = application(myGig, other, theirs, gone, theirs);
        JobPost otherGig = save(JobPost.builder().isScreened(true).title(theirs).description(theirs).barangay(theirs).status(JobStatus.COMPLETED).poster(other)
            .images(new ArrayList<>(List.of(chatPhotoReport))).build());
        Application fromMe = application(otherGig, me, gone, theirs, gone);
        Review myReview = save(Review.builder().workType(Review.WorkType.STANDARD).workId(System.nanoTime()).reviewer(me).revieweeId(other.getId())
            .rating(4).comment(gone).photos(new ArrayList<>(List.of(mine("reviews")))).build());
        save(Review.builder().workType(Review.WorkType.STANDARD).workId(System.nanoTime()).reviewer(other).revieweeId(me.getId()).rating(5).comment(theirs).build());
        save(ChatMessage.builder().threadId(toMe.getId()).sender(me).body(gone).build());
        save(ChatMessage.builder().threadId(toMe.getId()).sender(other).body(theirs).build());
        Merchant otherStore = store(other, theirs, link("merchants"));
        save(MerchantProduct.builder().merchant(otherStore).name(theirs).image(sharedWithOther).price(10.0).build());
        MerchantOrder mineThere = order(me, otherStore, null, MerchantOrderStatus.DELIVERED, gone);
        order(other, store, myRider, MerchantOrderStatus.DELIVERED, theirs);
        Property otherStay = stay(other, theirs, link("service-providers"), link("service-providers"));
        StayBooking myBooking = booking(me, otherStay, room(otherStay, theirs, link("service-providers")), me, gone);
        booking(other, property, room, other, theirs);
        save(Notification.builder().user(me).type("GIG").title("t").body(gone).build());
        save(Notification.builder().user(other).actor(me).type("GIG").title("t").body(gone).build());
        save(Notification.builder().user(other).type("GIG").title("t").body(theirs).build());
        save(UserBlock.builder().blocker(other).blocked(me).build());
        report(other, me, ReportStatus.REJECTED);
        // Texts the server itself writes with a name in them
        chatNotices.postWithdrawalNotice(fromMe.getId(), me, other, "t", "");
        save(Notification.builder().user(other).type("GIG").title("t").body("with " + gone).eventKey("remind-today:" + myGig.getId() + ":x").build());
        save(Notification.builder().user(other).type("GIG").title("t").body("for " + gone).eventKey("remind-tomorrow:" + gigIWorkedOn(gone).getId() + ":x").build());
        save(Notification.builder().user(other).type("STAY").title("t").body(gone + " arrives").eventKey("remind-stay-today:" + myBooking.getId() + ":x").build());
        for (int i = 0; i < 3; i++) {
            Report noShow = save(Report.builder().reporter(other).targetUser(me).type(ReportType.GIG_REPORT).reason("No-show").status(ReportStatus.PENDING).build());
            tx.executeWithoutResult(t -> strikes.confirm(em.find(Report.class, noShow.getId())));
        }
        db.update("UPDATE reports SET reported_at = ? WHERE target_user_id = ?", ManilaTime.now().minusMonths(7), me.getId());
        db.update("UPDATE users SET paused_until = NULL WHERE id = ?", me.getId());
        save(Report.builder().reporter(me).targetUser(other).type(ReportType.USER_REPORT).reason("Other").status(ReportStatus.RESOLVED).build());
        save(GigcoinTopupRequest.builder().user(me).referenceNumber(UUID.randomUUID().toString()).amountPhp(50).gigcoinsAmount(50).paymentMethod("GCASH").status(TopupStatus.APPROVED).build());
        for (String kind : List.of("strike", "store-new", "service-new", "property-new", "rider-new", "report-new", "topup-new")) awaitAlert(kind);
        assertEquals(17, find(gone).size(), "the marker must be in every table first: " + find(gone));

        delete(me);

        // At once: who they are. The rest waits, files too.
        User closed = users.findById(me.getId()).orElseThrow();
        assertEquals("Deleted", closed.getFirstName());
        assertNull(closed.getProfileImage());
        assertNotNull(closed.getDeletedAt());
        assertEquals(Boolean.FALSE, db.queryForObject("SELECT is_available FROM partner_riders WHERE id = ?", Boolean.class, myRider.getId()));
        String before = rows(gone);
        daysLater(me, 29);
        assertFalse(erased(me));
        assertEquals(before, rows(gone));
        verify(cloudinary, never()).deletePhoto(anyString());

        String othersBefore = rows(theirs);
        // The price talks are shared: only the other side's words are compared there.
        daysLater(me, 30);

        assertTrue(erased(me));
        assertEquals(Map.of(), find(gone));
        for (String url : myPhotos) {
            verify(cloudinary).deletePhoto(publicId(url));
            assertEquals(Map.of(), find(publicId(url)), url);
        }
        verify(cloudinary, times(myPhotos.size())).deletePhoto(anyString());
        assertEquals(1, find(publicId(sharedWithOther)).get("merchant_products"));

        // Others keep their words; only my side of the two price talks changed.
        assertEquals(withoutTalks(othersBefore), withoutTalks(rows(theirs)));
        for (Application a : List.of(toMe, fromMe)) {
            String talk = db.queryForObject("SELECT CAST(offer_history AS text) FROM applications WHERE id = ?", String.class, a.getId());
            assertTrue(talk.contains(theirs) && talk.contains("450") && talk.contains("400"), talk);
        }
        pagesStillOpen(other, List.of("/jobs/" + myGig.getId(), "/jobs/" + otherGig.getId(), "/jobs/mine", "/applications/mine", "/applications/job/" + otherGig.getId(),
            "/merchant-orders/mine", "/merchant-orders/store", "/merchant-orders/" + mineThere.getId(), "/stays/mine", "/stays/property/" + otherStay.getId(),
            "/stays/" + myBooking.getId(), "/chat/threads", "/chat/threads/" + toMe.getId() + "/messages", "/chat/threads/" + fromMe.getId() + "/messages",
            "/users/" + other.getId() + "/reviews", "/merchants/" + otherStore.getId() + "/reviews", "/notifications", "/reports", "/favorites", "/blocks", "/users/me/export"));
        pagesStillOpen(admin, List.of("/admin/overview", "/admin/gigs", "/admin/gigs/" + myGig.getId(), "/admin/applications", "/admin/users", "/admin/reports",
            "/admin/merchants", "/admin/merchants/" + store.getId(), "/admin/service-providers", "/admin/service-providers/" + service.getId(),
            "/admin/properties", "/admin/properties/" + property.getId(), "/admin/stays", "/admin/products"));
        assertEquals("", db.queryForObject("SELECT description FROM job_posts WHERE id = ?", String.class, myGig.getId()));
        // Records stay.
        assertEquals("Title kept", db.queryForObject("SELECT title FROM job_posts WHERE id = ?", String.class, myGig.getId()));
        assertEquals(4, db.queryForObject("SELECT rating FROM reviews WHERE id = ?", Integer.class, myReview.getId()));
        assertEquals("REF-KEPT", db.queryForObject("SELECT reference_number FROM merchant_orders WHERE id = ? AND proof_url IS NOT NULL AND item_subtotal = 250", String.class, mineThere.getId()));
        assertEquals(900.0, db.queryForObject("SELECT total_price FROM stay_bookings WHERE id = ?", Double.class, myBooking.getId()));
        assertEquals("Deleted store", db.queryForObject("SELECT name FROM merchants WHERE id = ?", String.class, store.getId()));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM reports WHERE target_user_id = ? AND note = 'note kept'", Integer.class, me.getId()));
    }

    private JobPost gigIWorkedOn(String pitch) {
        JobPost job = save(JobPost.builder().title("t").status(JobStatus.COMPLETED).poster(other).build());
        Application mine = save(Application.builder().job(job).applicant(me).pitch(pitch).status(ApplicationStatus.ACCEPTED).build());
        db.update("UPDATE job_posts SET accepted_application_id = ? WHERE id = ?", mine.getId(), job.getId());
        return job;
    }

    /** These alerts are written on another thread. */
    private void awaitAlert(String kind) {
        for (int i = 0; i < 100; i++) {
            if (db.queryForObject("SELECT COUNT(*) FROM notifications WHERE event_key LIKE ? AND actor_id IS NULL AND body LIKE ?", Integer.class, kind + ":%", "%" + gone + "%") > 0) return;
            try { Thread.sleep(50); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        fail("no " + kind + " alert with the name");
    }

    private void pagesStillOpen(User who, List<String> paths) {
        for (String path : paths) {
            try {
                var res = http.perform(get("/api/v1" + path).header("Authorization", "Bearer " + jwt.issue(who))).andReturn().getResponse();
                assertEquals(200, res.getStatus(), path + " " + res.getContentAsString());
                assertFalse(res.getContentAsString().contains(gone), path);
            } catch (Exception e) {
                throw new AssertionError(path, e);
            }
        }
    }

    private static String withoutTalks(String rows) { return rows.replaceAll("(?m)^applications.*\n", ""); }

    @Test
    void aReportInTheWaitStopsItUntilAnAdminDecides() {
        JobPost gig = save(JobPost.builder().title("t").description(gone).status(JobStatus.COMPLETED).poster(me).build());
        delete(me);
        Report r = report(other, me, ReportStatus.PENDING);

        daysLater(me, 40);
        assertFalse(erased(me));
        assertEquals(Set.of("job_posts"), find(gone).keySet());

        db.update("UPDATE reports SET status = 'RESOLVED' WHERE id = ?", r.getId());
        erase.sweep();
        assertTrue(erased(me));
        assertEquals("", db.queryForObject("SELECT description FROM job_posts WHERE id = ?", String.class, gig.getId()));
    }

    @Test
    void suspendedAndLiveAccountsAreNeverErased() {
        save(JobPost.builder().title("t").description(gone).status(JobStatus.COMPLETED).poster(me).build());
        db.update("UPDATE users SET enabled = false WHERE id = ?", me.getId());
        erase.sweep();
        assertFalse(erased(me));
        assertEquals(Set.of("job_posts"), find(gone).keySet());
    }

    @Test
    void aFailedFileDeleteIsTriedAgainAndASharedPhotoStaysUntilNobodyShowsIt() {
        String stuck = link("gigs"), shared = link("gigs");
        save(JobPost.builder().title("t").status(JobStatus.COMPLETED).poster(me).images(new ArrayList<>(List.of(stuck, shared))).build());
        JobPost theirs = save(JobPost.builder().title("t").status(JobStatus.COMPLETED).poster(other).images(new ArrayList<>(List.of(shared))).build());
        doThrow(new IllegalStateException("down")).doNothing().when(cloudinary).deletePhoto(publicId(stuck));
        delete(me);

        daysLater(me, 30);
        assertTrue(erased(me));
        assertEquals(new LinkedHashSet<>(List.of(stuck, shared)), new LinkedHashSet<>(uploads.findByUserId(me.getId()).stream().map(PhotoUpload::getUrl).sorted(
            java.util.Comparator.comparing(u -> u.equals(shared))).toList()));

        erase.sweep();
        assertEquals(List.of(shared), uploads.findByUserId(me.getId()).stream().map(PhotoUpload::getUrl).toList());
        verify(cloudinary, never()).deletePhoto(publicId(shared));

        db.update("DELETE FROM job_post_images WHERE job_post_id = ?", theirs.getId());
        erase.sweep();
        verify(cloudinary).deletePhoto(publicId(shared));
        assertTrue(uploads.findByUserId(me.getId()).isEmpty());
    }

    @Test
    void everythingStillOpenHoldsTheDeletion() {
        Merchant otherStore = store(other, "x", null);
        // An order with no rider yet must hold too.
        MerchantOrder o = order(me, otherStore, null, MerchantOrderStatus.SEARCHING_RIDER, "x");
        assertTrue(refusal(me).contains("active order"));
        db.update("UPDATE merchant_orders SET status = 'DELIVERED', flagged_at = now() WHERE id = ?", o.getId());
        assertTrue(refusal(me).contains("still checking one of your orders"));
        db.update("UPDATE merchant_orders SET flagged_at = NULL WHERE id = ?", o.getId());

        User third = user();
        MerchantOrder ride = order(third, otherStore, rider(me, "x", null), MerchantOrderStatus.PICKED_UP, "x");
        assertTrue(refusal(me).contains("active delivery"));
        // A rider fee somebody still has to settle
        db.update("UPDATE merchant_orders SET status = 'DELIVERED', payment_method = 'ONLINE_PAYMENT', rider_fee_reported_at = now() WHERE id = ?", ride.getId());
        assertTrue(refusal(me).contains("still checking one of your orders"));
        db.update("UPDATE merchant_orders SET rider_fee_paid_at = now() WHERE id = ?", ride.getId());

        GigcoinTopupRequest topup = save(GigcoinTopupRequest.builder().user(me).referenceNumber(UUID.randomUUID().toString()).amountPhp(50).gigcoinsAmount(50)
            .paymentMethod("GCASH").status(TopupStatus.PENDING).build());
        assertTrue(refusal(me).contains("top-up is still being checked"));
        db.update("UPDATE gigcoin_topup_requests SET status = 'REJECTED' WHERE id = ?", topup.getId());

        Report r = report(other, me, ReportStatus.PENDING);
        assertTrue(refusal(me).contains("still open"));
        db.update("UPDATE reports SET status = 'RESOLVED' WHERE id = ?", r.getId());
        assertTrue(refusal(me).contains("confirmed in the last 6 months"));
        db.update("UPDATE reports SET reported_at = ? WHERE id = ?", ManilaTime.now().minusMonths(7), r.getId());

        db.update("UPDATE users SET paused_until = ? WHERE id = ?", ManilaTime.now().plusDays(2), me.getId());
        assertTrue(refusal(me).contains("paused"));
        db.update("UPDATE users SET paused_until = ? WHERE id = ?", ManilaTime.now().minusDays(2), me.getId());

        // The one who reported, and a report that was turned down, hold nothing.
        report(me, other, ReportStatus.RESOLVED);
        report(other, me, ReportStatus.REJECTED);
        delete(me);
        assertNotNull(users.findById(me.getId()).orElseThrow().getDeletedAt());
    }
}
