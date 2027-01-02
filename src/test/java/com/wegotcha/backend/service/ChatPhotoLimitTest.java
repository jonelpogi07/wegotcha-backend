package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** The whole send path on a real database: the daily counts, two sends at once, and the push after commit. */
@SpringBootTest
@AutoConfigureMockMvc
class ChatPhotoLimitTest {
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    @Autowired MockMvc http;
    @Autowired UserRepository users;
    @Autowired JobPostRepository jobs;
    @Autowired ApplicationRepository applications;
    @Autowired ChatPhotoRepository photos;
    @Autowired ChatMessageRepository messages;
    @Autowired JwtService jwt;
    @MockBean CloudinaryService cloudinary;
    @MockBean PushService push;

    private User worker, poster;
    private long thread;

    @BeforeEach
    void chat() {
        photos.deleteAll();
        when(cloudinary.uploadAs(any(), anyString())).thenAnswer(i -> {
            Thread.sleep(200);
            return "https://res.cloudinary.com/x/a.jpg";
        });
        worker = user();
        poster = user();
        thread = chatBetween(poster, worker);
    }

    @AfterEach
    void clean() { photos.deleteAll(); }

    private User user() {
        return users.save(User.builder().email(UUID.randomUUID() + "@photo.test").password("x").firstName("A").lastName("B").role(Role.USER).build());
    }

    private long chatBetween(User poster, User applicant) {
        JobPost job = jobs.save(JobPost.builder().title("Wash").poster(poster).status(JobStatus.OPEN).isScreened(true).build());
        return applications.save(Application.builder().job(job).applicant(applicant).status(ApplicationStatus.ACCEPTED).build()).getId();
    }

    private MvcResult post(long threadId, String key) throws Exception {
        return http.perform(multipart("/api/v1/chat/threads/" + threadId + "/photos")
                .file(new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG)).param("clientKey", key)
                .header("Authorization", "Bearer " + jwt.issue(worker))).andReturn();
    }

    private int status(long threadId) throws Exception {
        return post(threadId, UUID.randomUUID().toString()).getResponse().getStatus();
    }

    private void stored(int count, Long userId, long threadId, LocalDateTime at, LocalDateTime deletedAt) {
        List<ChatPhoto> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rows.add(ChatPhoto.builder().userId(userId).threadId(threadId).clientKey(UUID.randomUUID().toString())
                    .publicId("gig-marketplace/chat/" + UUID.randomUUID()).messageId(1L).createdAt(at).deletedAt(deletedAt).build());
        }
        photos.saveAll(rows);
    }

    @Test
    void sendsOnceAndPushesAfterCommit() throws Exception {
        String first = post(thread, "same").getResponse().getContentAsString();
        String again = post(thread, "same").getResponse().getContentAsString();

        assertTrue(first.contains("\"type\":\"photo\""), first);
        assertEquals(first.split(",")[0], again.split(",")[0]);
        assertEquals(1, messages.findByThreadIdOrderByCreatedAtAscIdAsc(thread).size());
        assertTrue(messages.hasConversation(thread));
        assertEquals(400, http.perform(multipart("/api/v1/chat/threads/" + thread + "/photos").param("clientKey", "none")
                .header("Authorization", "Bearer " + jwt.issue(worker))).andReturn().getResponse().getStatus());
        verify(cloudinary, times(1)).uploadAs(any(), anyString());
        // Only this chat's recipient: a slow push from another test can land late.
        verify(push, timeout(5000)).sendChat(argThat(u -> u != null && u.getId().equals(poster.getId())), anyString(), eq("Photo"), anyString(), anyString());
    }

    @Test
    void aFailedUploadDoesNotUseUpThePlaceAndTheSameKeyWorksAgain() throws Exception {
        when(cloudinary.uploadAs(any(), anyString()))
                .thenThrow(new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_GATEWAY))
                .thenReturn("https://res.cloudinary.com/x/a.jpg");
        assertEquals(502, post(thread, "again").getResponse().getStatus());
        assertEquals(0, photos.count());
        assertEquals(200, post(thread, "again").getResponse().getStatus());
        assertEquals(1, messages.findByThreadIdOrderByCreatedAtAscIdAsc(thread).size());
    }

    @Test
    void theEleventhInOneChatAndTheTwentyFirstAcrossChats() throws Exception {
        LocalDateTime today = ManilaTime.today().atStartOfDay();
        // Deleted photos still count for the day they were sent; yesterday's do not.
        stored(9, worker.getId(), thread, today, ManilaTime.now());
        stored(5, worker.getId(), thread, today.minusSeconds(1), null);

        assertEquals(200, status(thread));
        MvcResult eleventh = post(thread, "eleven");
        assertEquals(429, eleventh.getResponse().getStatus());
        assertTrue(eleventh.getResponse().getContentAsString().contains("You've reached today's photo limit. You can still send messages."),
                eleventh.getResponse().getContentAsString());

        stored(10, worker.getId(), -1L, today, null);
        long second = chatBetween(user(), worker);
        assertEquals(429, status(second));
        verify(cloudinary, times(1)).uploadAs(any(), anyString());
    }

    @Test
    void theTwoHundredAndFirstOverall() throws Exception {
        stored(199, poster.getId(), -1L, ManilaTime.today().atStartOfDay(), null);
        assertEquals(200, status(thread));
        MvcResult over = post(thread, "over");
        assertEquals(429, over.getResponse().getStatus());
        assertTrue(over.getResponse().getContentAsString().contains("Photos are unavailable until tomorrow."));
        verify(cloudinary, times(1)).uploadAs(any(), anyString());
    }

    @Test
    void twoSendsAtOnceCannotBothTakeTheTenthPlace() throws Exception {
        stored(9, worker.getId(), thread, ManilaTime.now(), null);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Integer> send = () -> { go.await(); return status(thread); };
        Future<Integer> a = pool.submit(send), b = pool.submit(send);
        go.countDown();
        List<Integer> answers = new ArrayList<>(List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS)));
        pool.shutdown();
        answers.sort(null);

        assertEquals(List.of(200, 429), answers);
        verify(cloudinary, times(1)).uploadAs(any(), anyString());
    }
}
