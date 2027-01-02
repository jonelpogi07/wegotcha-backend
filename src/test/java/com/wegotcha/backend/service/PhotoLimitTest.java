package com.wegotcha.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Daily photo limits, the active gig limit and deleting replaced photos, on a real database. No test transaction: deletes run after commit. */
@SpringBootTest
@AutoConfigureMockMvc
class PhotoLimitTest {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0};
    private static final String GIGS_FULL = "You've reached the limit for active gigs. Finish or cancel one to post another.";
    private static final String GIG_PHOTOS_FULL = "You've reached today's limit for gig photos. Please try again tomorrow.";
    private static final String PROFILE_PHOTOS_FULL = "You've reached today's limit for profile photos. Please try again tomorrow.";

    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;
    @Autowired PhotoUploadRepository uploads;
    @Autowired SystemSettingsService settings;
    @Autowired JwtService jwt;
    @Autowired ReviewRepository reviews;
    @Autowired PhotoUploadService service;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;
    @MockBean CloudinaryService cloudinary;

    private User me;

    @BeforeEach
    void start() {
        uploads.deleteAll();
        limits(0, 0, 0);
        when(cloudinary.uploadAs(any(), anyString())).thenAnswer(i -> {
            Thread.sleep(100);
            return link(i.getArgument(1));
        });
        me = user(Role.USER);
    }

    @AfterEach
    void clean() {
        limits(0, 0, 0);
        uploads.deleteAll();
    }

    private void limits(int gigs, int gigPhotos, int profilePhotos) {
        settings.update(s -> {
            s.setMaxActiveGigs(gigs);
            s.setGigPhotosPerDay(gigPhotos);
            s.setProfilePhotosPerDay(profilePhotos);
            s.setReviewPhotosPerDay(0);
            return s;
        });
    }

    private static String link(String publicId) {
        return "https://res.cloudinary.com/" + UploadUrl.configuredCloudName() + "/image/upload/v1/" + publicId + ".jpg";
    }

    private User user(Role role) {
        return users.save(User.builder().email(UUID.randomUUID() + "@limit.test").password("x").firstName("A").lastName("B")
                .phone("09" + String.format("%09d", ThreadLocalRandom.current().nextInt(1_000_000_000))).role(role).build());
    }

    private MvcResult send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request, User who) throws Exception {
        return http.perform(request.header("Authorization", "Bearer " + jwt.issue(who))).andReturn();
    }

    private MvcResult upload(String kind, User who) throws Exception {
        return send(multipart("/api/v1/uploads/" + kind).file(new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG)), who);
    }

    private String uploaded(String kind, User who) throws Exception {
        MvcResult r = upload(kind, who);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json.readTree(r.getResponse().getContentAsString()).get("url").asText();
    }

    private static void refused(int status, String text, MvcResult r) throws Exception {
        assertEquals(status, r.getResponse().getStatus());
        assertTrue(r.getResponse().getContentAsString().contains(text), r.getResponse().getContentAsString());
    }

    private Map<String, Object> gigBody(List<String> images) {
        Map<String, Object> body = new HashMap<>(Map.of("title", "Wash", "description", "Wash the car", "category", "OTHER",
                "compensationType", "FIXED", "amount", 500, "paymentMethods", List.of("CASH"), "timing", "FLEXIBLE", "noVenue", true));
        body.put("images", images);
        return body;
    }

    private MvcResult postGig(User who, List<String> images) throws Exception {
        return send(post("/api/v1/jobs").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(gigBody(images))), who);
    }

    private long posted(List<String> images) throws Exception {
        MvcResult r = postGig(me, images);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private void editGig(long id, List<String> images) throws Exception {
        MvcResult r = send(put("/api/v1/jobs/" + id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(gigBody(images))), me);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
    }

    private void profile(String url) throws Exception {
        MvcResult r = send(put("/api/v1/users/me").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("profileImage", url))), me);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
    }

    private PhotoUpload row(String url) {
        return uploads.findAll().stream().filter(p -> url.equals(p.getUrl())).findFirst().orElseThrow();
    }

    private static String publicId(String url) {
        return url.substring(url.indexOf("gig-marketplace/"), url.length() - 4);
    }

    /** Waits for the background delete to finish, which includes saving deleted_at. */
    private void assertDeleted(String url) throws Exception {
        verify(cloudinary, timeout(5000)).deletePhoto(publicId(url));
        for (int i = 0; i < 100 && row(url).getDeletedAt() == null; i++) Thread.sleep(50);
        assertNotNull(row(url).getDeletedAt());
    }

    private void assertKept(String url) {
        verify(cloudinary, never()).deletePhoto(publicId(url));
    }

    private void stored(int count, PhotoUpload.Kind kind, LocalDateTime at) {
        for (int i = 0; i < count; i++) {
            String id = "gig-marketplace/x/" + UUID.randomUUID();
            uploads.save(PhotoUpload.builder().userId(me.getId()).kind(kind).publicId(id).url(link(id)).createdAt(at).deletedAt(at).build());
        }
    }

    @Test
    void noLimitByDefaultAndEveryUploadIsStillRecorded() throws Exception {
        assertEquals(0, SystemSettings.builder().build().getMaxActiveGigs());
        String gig = uploaded("gig", me);
        uploaded("gig", me);
        String face = uploaded("profile", me);
        assertTrue(gig.contains("gig-marketplace/gigs/"), gig);
        assertTrue(face.contains("gig-marketplace/profiles/"), face);
        assertEquals(PhotoUpload.Kind.GIG, row(gig).getKind());
        assertEquals(3, uploads.count());
        for (int i = 0; i < 4; i++) posted(null);
    }

    @Test
    void dailyLimitsCountTodayOnlyAndDeletedPhotosToo() throws Exception {
        limits(0, 2, 1);
        LocalDateTime today = ManilaTime.today().atStartOfDay();
        stored(1, PhotoUpload.Kind.GIG, today);
        stored(5, PhotoUpload.Kind.GIG, today.minusSeconds(1));
        stored(5, PhotoUpload.Kind.PROFILE, today.minusSeconds(1));

        uploaded("gig", me);
        refused(429, GIG_PHOTOS_FULL, upload("gig", me));
        uploaded("profile", me);
        refused(429, PROFILE_PHOTOS_FULL, upload("profile", me));
        uploaded("gig", user(Role.USER));
        verify(cloudinary, times(3)).uploadAs(any(), anyString());
    }

    @Test
    void reviewPhotosHaveTheirOwnDailyLimit() throws Exception {
        for (int i = 0; i < 3; i++) uploaded("review", me);
        settings.update(s -> { s.setReviewPhotosPerDay(4); return s; });
        String last = uploaded("review", me);
        assertTrue(last.contains("gig-marketplace/reviews/"), last);
        refused(429, "You've reached today's limit for review photos. Please try again tomorrow.", upload("review", me));
        uploaded("gig", me);
        uploaded("review", user(Role.USER));
    }

    @Test
    void aReviewPhotoUsedInAGigIsNotDeletedWithIt() throws Exception {
        String review = uploaded("review", me);
        String old = uploaded("gig", me);
        editGig(posted(List.of(review, old)), List.of());
        assertDeleted(old);
        assertKept(review);
    }

    @Test
    void aFailedUploadDoesNotCountAndABadFileIsNeverReserved() throws Exception {
        limits(0, 1, 0);
        when(cloudinary.uploadAs(any(), anyString()))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY))
                .thenAnswer(i -> link(i.getArgument(1)));
        assertEquals(502, upload("gig", me).getResponse().getStatus());
        assertEquals(0, uploads.count());
        verify(cloudinary).deletePhoto(startsWith("gig-marketplace/gigs/"));
        assertEquals(400, send(multipart("/api/v1/uploads/gig").file(new MockMultipartFile("file", "a.txt", "text/plain", JPEG)), me)
                .getResponse().getStatus());
        assertEquals(0, uploads.count());
        uploaded("gig", me);
    }

    @Test
    void twoUploadsAtOnceCannotBothTakeTheLastPlace() throws Exception {
        limits(0, 1, 0);
        assertEquals(List.of(200, 429), both(() -> upload("gig", me).getResponse().getStatus()));
        verify(cloudinary, times(1)).uploadAs(any(), anyString());
    }

    @Test
    void twoPostsAtOnceCannotBothTakeTheLastPlace() throws Exception {
        limits(1, 0, 0);
        assertEquals(List.of(200, 409), both(() -> postGig(me, null).getResponse().getStatus()));
    }

    private static List<Integer> both(Callable<Integer> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Integer> waiting = () -> { go.await(); return call.call(); };
        Future<Integer> a = pool.submit(waiting), b = pool.submit(waiting);
        go.countDown();
        List<Integer> answers = new ArrayList<>(List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS)));
        pool.shutdown();
        answers.sort(null);
        return answers;
    }

    @Test
    void onlyOpenAndInProgressGigsOfTheirOwnCountAndBookingsDoNot() throws Exception {
        User other = user(Role.USER);
        gig(me, JobStatus.COMPLETED, null, GigSourceType.STANDARD);
        gig(me, JobStatus.CANCELLED, null, GigSourceType.STANDARD);
        gig(me, JobStatus.OPEN, other.getId(), GigSourceType.STANDARD);
        gig(me, JobStatus.OPEN, null, GigSourceType.SERVICE);
        gig(other, JobStatus.OPEN, null, GigSourceType.STANDARD);
        gig(me, JobStatus.IN_PROGRESS, null, GigSourceType.STANDARD);

        limits(2, 0, 0);
        posted(null);
        refused(409, GIGS_FULL, postGig(me, null));
        limits(0, 0, 0);
        posted(null);
    }

    private void gig(User poster, JobStatus status, Long target, GigSourceType source) {
        jobs.save(JobPost.builder().title("Old").poster(poster).status(status).targetGigsterId(target).sourceType(source).build());
    }

    @Test
    void aReplacedGigPhotoIsDeletedButSharedForeignAndUnknownOnesStay() throws Exception {
        String shared = uploaded("gig", me);
        String foreign = uploaded("gig", user(Role.USER));
        String unknown = link("gig-marketplace/gigs/old-one");
        String stays = uploaded("gig", me);
        long id = posted(List.of(shared, foreign, unknown, stays));
        posted(List.of(shared)); // "Post again"
        String fresh = uploaded("gig", me);
        editGig(id, List.of(shared, foreign, unknown, fresh));
        assertDeleted(stays); // removed and nobody else's: goes

        String last = uploaded("gig", me);
        editGig(id, List.of(last));
        assertDeleted(fresh); // the last candidate of this edit, so the others have been looked at
        assertKept(shared);
        assertKept(foreign);
        assertKept(unknown);
        assertKept(last);
        assertNull(row(foreign).getDeletedAt());
        verify(cloudinary, times(2)).deletePhoto(anyString());
    }

    @Test
    void aReplacedProfilePhotoAndOlderUnsavedOnesAreDeleted() throws Exception {
        String first = uploaded("profile", me);
        profile(first);
        String usedByGig = uploaded("profile", me);
        String neverSaved = uploaded("profile", me);
        posted(List.of(usedByGig));
        String second = uploaded("profile", me);
        String newer = uploaded("profile", me);
        profile(second);

        assertDeleted(first);
        assertDeleted(neverSaved);
        assertKept(usedByGig);
        assertKept(second);
        assertKept(newer);
        assertEquals(second, users.findById(me.getId()).orElseThrow().getProfileImage());
    }

    @Test
    void aPhotoFromBeforeThisChangeIsReplacedWithoutTouchingIt() throws Exception {
        String old = link("gig-marketplace/profiles/before");
        me.setProfileImage(old);
        users.save(me);
        String next = uploaded("profile", me);
        profile(next);
        String last = uploaded("profile", me);
        profile(last);
        assertDeleted(next);
        assertKept(old);
        assertKept(last);
    }

    @Test
    void aFailingDeleteLeavesTheSaveInPlace() throws Exception {
        doThrow(new IllegalStateException("down")).when(cloudinary).deletePhoto(anyString());
        String first = uploaded("profile", me);
        profile(first);
        String second = uploaded("profile", me);
        profile(second);
        verify(cloudinary, timeout(5000)).deletePhoto(publicId(first));
        assertNull(row(first).getDeletedAt());
        assertEquals(second, users.findById(me.getId()).orElseThrow().getProfileImage());

        String photo = uploaded("gig", me);
        long id = posted(List.of(photo));
        editGig(id, List.of());
        verify(cloudinary, timeout(5000)).deletePhoto(publicId(photo));
        assertNull(row(photo).getDeletedAt());
        assertTrue(jobs.countActiveGigs(me.getId()) == 1);
    }

    @Test
    void theSettingsRoundTripAndRefuseOutOfRange() throws Exception {
        User admin = user(Role.ADMIN);
        MvcResult saved = send(patch("/api/v1/admin/settings").contentType(MediaType.APPLICATION_JSON)
                .content("{\"maxActiveGigs\":3,\"gigPhotosPerDay\":1000,\"profilePhotosPerDay\":1,\"reviewPhotosPerDay\":7}"), admin);
        assertEquals(200, saved.getResponse().getStatus(), saved.getResponse().getContentAsString());
        for (String body : List.of(saved.getResponse().getContentAsString(),
                send(get("/api/v1/admin/settings"), admin).getResponse().getContentAsString(),
                send(get("/api/v1/settings"), me).getResponse().getContentAsString())) {
            var tree = json.readTree(body);
            assertEquals(3, tree.get("maxActiveGigs").asInt(), body);
            assertEquals(1000, tree.get("gigPhotosPerDay").asInt(), body);
            assertEquals(1, tree.get("profilePhotosPerDay").asInt(), body);
            assertEquals(7, tree.get("reviewPhotosPerDay").asInt(), body);
        }
        for (String field : List.of("maxActiveGigs", "gigPhotosPerDay", "profilePhotosPerDay", "reviewPhotosPerDay")) {
            for (int bad : new int[]{-1, 1001}) {
                assertEquals(400, send(patch("/api/v1/admin/settings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"" + field + "\":" + bad + "}"), admin).getResponse().getStatus(), field);
            }
        }
    }

    private void deleteAccount(User who) throws Exception {
        who = users.findById(who.getId()).orElseThrow();
        who.setPassword(encoder.encode("pw"));
        users.save(who);
        MvcResult r = send(delete("/api/v1/users/me").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"pw\",\"forfeitGigCoins\":true}"), who);
        assertEquals(204, r.getResponse().getStatus(), r.getResponse().getContentAsString());
    }

    private JobPost ended(User poster, List<String> images) {
        return jobs.save(JobPost.builder().title("Old").status(JobStatus.COMPLETED).poster(poster).images(images)
                .createdAt(LocalDateTime.of(2026, 12, 1, 8, 0)).updatedAt(LocalDateTime.of(2026, 12, 2, 8, 0)).build());
    }

    private Review review(User by, List<String> photos) {
        return reviews.save(Review.builder().workType(Review.WorkType.STANDARD).workId(ThreadLocalRandom.current().nextLong(1L << 40))
                .reviewer(by).revieweeId(1L).rating(4).comment("Good").photos(photos).build());
    }

    private static String unrecorded(String folder) { return link("gig-marketplace/" + folder + "/" + UUID.randomUUID()); }

    private void assertGone(String url) throws Exception {
        verify(cloudinary, timeout(5000)).deletePhoto(publicId(url));
        for (int i = 0; i < 100 && uploads.existsByPublicId(publicId(url)); i++) Thread.sleep(50);
        assertFalse(uploads.existsByPublicId(publicId(url)));
    }

    @Test
    void aDeletedAccountLosesItsPhotosButKeepsItsGigsAndRatings() throws Exception {
        String unsaved = uploaded("profile", me), face = uploaded("profile", me), gigPhoto = uploaded("gig", me), reviewPhoto = uploaded("review", me);
        String oldGigPhoto = unrecorded("gigs"), shopPhoto = unrecorded("service-packages");
        String shared = unrecorded("gigs");
        User other = user(Role.USER);
        String othersUnused = uploaded("gig", other);
        ended(other, List.of(shared));
        profile(face);
        clearInvocations(cloudinary);
        JobPost gig = ended(me, List.of(gigPhoto, shopPhoto, oldGigPhoto, othersUnused, shared));
        Review review = review(me, List.of(reviewPhoto));

        deleteAccount(me);

        for (String url : List.of(face, gigPhoto, reviewPhoto, oldGigPhoto)) assertGone(url);
        for (int i = 0; i < 100 && !uploads.findByUserId(me.getId()).stream().allMatch(p -> shared.equals(p.getUrl())); i++) Thread.sleep(50);
        assertEquals(List.of(shared), uploads.findByUserId(me.getId()).stream().map(PhotoUpload::getUrl).toList());
        for (String url : List.of(shared, othersUnused, shopPhoto)) assertKept(url);
        JobPost after = jobs.findById(gig.getId()).orElseThrow();
        assertTrue(jobs.isImageInUse(shopPhoto));
        for (String url : List.of(gigPhoto, oldGigPhoto, othersUnused)) assertFalse(jobs.isImageInUse(url));
        assertEquals(gig.getUpdatedAt(), after.getUpdatedAt());
        Review kept = reviews.findById(review.getId()).orElseThrow();
        assertNull(kept.getPhotos());
        assertEquals("Good", kept.getComment());
        assertEquals(4, kept.getRating());
    }

    @Test
    void theSweepFinishesAFailedDeleteAndCoversAccountsDeletedEarlier() throws Exception {
        String stuck = uploaded("gig", me);
        doThrow(new IllegalStateException("down")).doNothing().when(cloudinary).deletePhoto(publicId(stuck));
        deleteAccount(me);
        verify(cloudinary, timeout(5000)).deletePhoto(publicId(stuck));
        assertTrue(uploads.existsByPublicId(publicId(stuck)));

        User earlier = user(Role.USER), active = user(Role.USER), suspended = user(Role.USER);
        earlier.setEmail("deleted-" + earlier.getId() + "@deleted.invalid");
        earlier.setEnabled(false);
        suspended.setEnabled(false);
        users.saveAll(List.of(earlier, suspended));
        String old = unrecorded("gigs"), rated = unrecorded("reviews"), activePhoto = unrecorded("gigs"), suspendedPhoto = unrecorded("gigs");
        ended(earlier, List.of(old));
        review(earlier, List.of(rated));
        ended(active, List.of(activePhoto));
        ended(suspended, List.of(suspendedPhoto));

        service.sweepDeletedAccounts();

        for (int i = 0; i < 100 && uploads.existsByPublicId(publicId(stuck)); i++) Thread.sleep(50);
        assertFalse(uploads.existsByPublicId(publicId(stuck)));
        assertGone(old);
        assertGone(rated);
        assertKept(activePhoto);
        assertKept(suspendedPhoto);
        assertFalse(uploads.findDeletedAccountsWithPhotos().contains(earlier.getId()));
    }
}
