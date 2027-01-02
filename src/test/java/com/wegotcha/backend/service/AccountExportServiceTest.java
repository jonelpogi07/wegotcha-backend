package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AccountExportServiceTest {
    private final JobPostRepository jobs = mock(JobPostRepository.class);
    private final ApplicationRepository applications = mock(ApplicationRepository.class);
    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final GigCoinTransactionRepository ledger = mock(GigCoinTransactionRepository.class);
    private final ChatMessageRepository chat = mock(ChatMessageRepository.class);
    private final AccountExportService service = new AccountExportService(jobs, applications, reviews, ledger, chat, mock(FavoriteRepository.class), mock(SavedPinRepository.class), mock(InviteService.class),
        mock(com.wegotcha.backend.repository.ChatPhotoRepository.class));

    private final User me = User.builder().id(1L).email("me@example.com").password("secret-hash")
        .firstName("Me").lastName("User").tokenVersion(7).build();

    @Test
    void exportContainsProfileGigsApplicationsReviewsLedger() {
        when(jobs.findByPosterId(eq(1L), any())).thenReturn(new PageImpl<>(List.of(
            JobPost.builder().id(9L).title("Garden").status(JobStatus.COMPLETED).build())));
        when(applications.findByApplicantId(1L)).thenReturn(List.of(
            Application.builder().id(3L).status(ApplicationStatus.ACCEPTED).pitch("hi").build()));
        when(reviews.findByReviewerId(1L)).thenReturn(List.of(
            Review.builder().id(4L).rating(5).comment("good").build()));
        when(reviews.findByRevieweeId(1L)).thenReturn(List.of());
        when(ledger.findByUserIdOrderByCreatedAtAsc(1L)).thenReturn(List.of(
            GigCoinTransaction.builder().id(5L).type(TransactionType.SIGNUP_BONUS).amount(3).balanceAfter(3).build()));
        when(chat.findBySenderIdOrderByCreatedAtAsc(1L)).thenReturn(List.of());

        Map<String, Object> out = service.export(me);

        assertTrue(out.containsKey("profile"));
        assertEquals(1, ((List<?>) out.get("postedGigs")).size());
        assertEquals(1, ((List<?>) out.get("applications")).size());
        assertEquals(1, ((List<?>) out.get("reviewsGiven")).size());
        assertEquals(1, ((List<?>) out.get("gigCoinTransactions")).size());
    }

    @Test
    void exportNeverContainsPasswordHashOrTokenVersion() {
        when(jobs.findByPosterId(eq(1L), any())).thenReturn(new PageImpl<>(List.of()));
        when(applications.findByApplicantId(1L)).thenReturn(List.of());
        when(reviews.findByReviewerId(1L)).thenReturn(List.of());
        when(reviews.findByRevieweeId(1L)).thenReturn(List.of());
        when(ledger.findByUserIdOrderByCreatedAtAsc(1L)).thenReturn(List.of());
        when(chat.findBySenderIdOrderByCreatedAtAsc(1L)).thenReturn(List.of());

        Map<String, Object> out = service.export(me);
        @SuppressWarnings("unchecked")
        Map<String, Object> profile = (Map<String, Object>) out.get("profile");

        assertFalse(profile.containsKey("password"));
        assertFalse(profile.containsKey("tokenVersion"));
        assertFalse(out.toString().contains("secret-hash"));
    }

    @Test
    void exportExcludesOtherUsersContactInfo() {
        User other = User.builder().id(2L).email("other@example.com").phone("09170000000")
            .password("other-hash").build();
        when(jobs.findByPosterId(eq(1L), any())).thenReturn(new PageImpl<>(List.of()));
        when(applications.findByApplicantId(1L)).thenReturn(List.of());
        when(reviews.findByReviewerId(1L)).thenReturn(List.of());
        when(reviews.findByRevieweeId(1L)).thenReturn(List.of());
        when(ledger.findByUserIdOrderByCreatedAtAsc(1L)).thenReturn(List.of());
        when(chat.findBySenderIdOrderByCreatedAtAsc(1L)).thenReturn(List.of(
            ChatMessage.builder().id(8L).threadId(45L).sender(other).body("hi").createdAt(LocalDateTime.now()).build()));

        String json = service.export(me).toString();

        assertTrue(json.contains("hi"));
        assertFalse(json.contains("other@example.com"));
        assertFalse(json.contains("09170000000"));
    }
}
