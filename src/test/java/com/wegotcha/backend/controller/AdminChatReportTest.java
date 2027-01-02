package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.AdminReportDTO;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The admin pages with a report that has no gig, and the saved photos, on a real database. */
@SpringBootTest
@Transactional
class AdminChatReportTest {
    @Autowired AdminController admin;
    @Autowired ReportRepository reports;
    @Autowired ChatPhotoRepository photos;
    @Autowired UserRepository users;
    @MockBean com.wegotcha.backend.service.CloudinaryService cloudinary;
    @MockBean com.wegotcha.backend.service.PushService push;

    @AfterEach
    void out() { SecurityContextHolder.clearContext(); }

    private User user(String first) {
        return users.save(User.builder().email(UUID.randomUUID() + "@admin.test").password("x").firstName(first).lastName("T").build());
    }

    private String photo(boolean deleted) {
        String url = "https://res.cloudinary.com/x/" + UUID.randomUUID() + ".jpg";
        photos.saveAndFlush(ChatPhoto.builder().threadId(-1L).userId(1L).clientKey(UUID.randomUUID().toString())
                .publicId(UUID.randomUUID().toString()).messageId(1L).url(url).createdAt(ManilaTime.now())
                .deletedAt(deleted ? ManilaTime.now() : null).build());
        return url;
    }

    @Test
    void listSearchAndDetailShowAStayReportAndOnlyTheLivePhotos() {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("admin", null, "ROLE_ADMIN"));
        String name = "Guest" + System.nanoTime();
        String live = photo(false), gone = photo(true);
        Report saved = reports.saveAndFlush(Report.builder().type(ReportType.CHAT_REPORT).reporter(user(name)).targetUser(user("Host"))
                .targetKind("STAY_BOOKING").targetId(12L).chatThreadId(-2_000_000_012L).chatSnapshot("Participant 1: Photo")
                .chatPhotos(List.of(gone, live)).reason("Other").build());

        List<AdminReportDTO> found = admin.reports(null, null, null, null, name, null, null, false, 0, 20).getContent();
        assertEquals(List.of(saved.getId()), found.stream().map(AdminReportDTO::getId).toList());
        assertEquals(List.of(live), found.get(0).getChatPhotos());
        assertEquals("STAY_BOOKING", found.get(0).getTargetKind());
        assertTrue(admin.reports(ReportStatus.PENDING, null, null, null, null, null, null, false, 0, 100).getContent().stream()
                .anyMatch(r -> r.getId().equals(saved.getId())));

        AdminReportDTO detail = admin.report(saved.getId());
        assertEquals(12L, detail.getTargetId());
        assertNull(detail.getJobId());
        assertEquals(List.of(live), detail.getChatPhotos());
    }
}
