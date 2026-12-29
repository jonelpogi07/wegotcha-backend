package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.controller.ApplicationController;
import com.wegotcha.backend.controller.JobController;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.JobPostDTO;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** My bookings and Requests from a real database: who was booked, the service picture, and who gets the number. Everything is rolled back. */
@SpringBootTest
@Transactional
class BookingListsTest {
    @Autowired EntityManager em;
    @Autowired JobController jobs;
    @Autowired ApplicationController applications;

    private <T> T save(T o) { em.persist(o); return o; }

    private User user(String first) {
        return save(User.builder().email(UUID.randomUUID() + "@example.test").password("x").firstName(first).lastName("T").role(Role.USER)
            .phone("09" + UUID.randomUUID().toString().substring(0, 9)).idVerifiedAt(ManilaTime.now()).build());
    }

    private void as(User u) { SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(u.getEmail(), "x", "ROLE_USER")); }

    @AfterEach
    void signOut() { SecurityContextHolder.clearContext(); }

    private JobPost booking(User client, User worker, JobStatus status, Long gigster, Long provider, Long item) {
        JobPost j = save(JobPost.builder().title("Clean").description("d").category(JobCategory.CLEANING).compensationType(CompensationType.FIXED)
            .amount(300.0).barangay("B").city("C").timing(JobTiming.SCHEDULED).scheduledAt(ManilaTime.now().plusDays(1)).poster(client).status(status)
            .sourceType(provider != null ? GigSourceType.SERVICE : GigSourceType.STANDARD).visibility(GigVisibility.DIRECT).isNegotiable(gigster != null)
            .targetGigsterId(gigster).targetProviderId(provider).orderItems(List.of(new OrderItem(item, "Deep clean", 1, 300.0, null))).build());
        save(Application.builder().job(j).applicant(worker).status(status == JobStatus.OPEN ? ApplicationStatus.INVITED : ApplicationStatus.ACCEPTED).build());
        return j;
    }

    @Test
    void bothSidesSeeThePictureAndOnlyTheClientOfAcceptedWorkGetsTheNumber() {
        User client = user("Bea"), mika = user("Mika"), owner = user("Olive");
        GigsterService clean = save(GigsterService.builder().owner(mika).name("Deep clean").skill(JobCategory.CLEANING).rate(300.0).photos(List.of("mop.jpg")).build());
        ServiceProvider shop = save(ServiceProvider.builder().owner(owner).name("Shine Co").barangay("B").city("C").category(ServiceCategory.values()[0]).thumbnailImage("shop.jpg").build());
        ServicePackage pack = save(ServicePackage.builder().provider(shop).name("Deep clean").image("pack.jpg").rate(300.0).build());
        Long waiting = booking(client, mika, JobStatus.OPEN, mika.getId(), null, clean.getId()).getId();
        Long on = booking(client, owner, JobStatus.IN_PROGRESS, null, shop.getId(), pack.getId()).getId();
        em.flush();
        em.clear();

        as(client);
        List<JobPostDTO> mine = jobs.mine(0, 20).getContent();
        JobPostDTO a = mine.stream().filter(j -> j.getId().equals(waiting)).findFirst().orElseThrow();
        JobPostDTO b = mine.stream().filter(j -> j.getId().equals(on)).findFirst().orElseThrow();
        assertEquals("Mika T", a.getBooked().getName());
        assertEquals("mop.jpg", a.getBooked().getPhoto());
        assertNull(a.getBooked().getPhone());
        assertEquals("Shine Co", b.getBooked().getName());
        assertEquals("pack.jpg", b.getBooked().getPhoto());
        assertEquals(owner.getPhone(), b.getBooked().getPhone());

        as(mika);
        JobPostDTO request = applications.mine(0, 20).getContent().get(0).getJob();
        assertEquals("mop.jpg", request.getBooked().getPhoto());
        assertNull(request.getBooked().getPhone());
        assertNotNull(request.getScheduledAt());
        assertTrue(request.getIsNegotiable(), "a counter offer is only shown on a negotiable booking");

        as(owner);
        JobPostDTO mineToAnswer = applications.mine(0, 20).getContent().get(0).getJob();
        JobPostDTO forTheShop = applications.byProvider(shop.getId()).get(0).getJob();
        for (JobPostDTO job : List.of(mineToAnswer, forTheShop)) {
            assertEquals("pack.jpg", job.getBooked().getPhoto());
            assertNull(job.getBooked().getPhone());
        }
    }
}
