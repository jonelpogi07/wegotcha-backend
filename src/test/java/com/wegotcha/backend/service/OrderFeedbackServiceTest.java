package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.CreateReviewRequest;
import com.wegotcha.backend.dto.CreateTargetReportRequest;
import com.wegotcha.backend.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderFeedbackServiceTest {
    private final MerchantOrderRepository merchantRepo = mock(MerchantOrderRepository.class);
    private final ReviewRepository reviewRepo = mock(ReviewRepository.class);
    private final UserRepository userRepo = mock(UserRepository.class);
    private final ReportRepository reportRepo = mock(ReportRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ChatMessageRepository chat = mock(ChatMessageRepository.class);
    private final OrderFeedbackService service = new OrderFeedbackService(merchantRepo, reviewRepo,
            userRepo, reportRepo, chat, currentUser, new ReportService(reportRepo, userRepo,
            mock(JobPostRepository.class), mock(ApplicationRepository.class), mock(ChatMessageRepository.class),
            mock(ChatNotificationService.class), mock(MerchantRepository.class), mock(ServiceProviderRepository.class),
            mock(PropertyRepository.class), mock(com.wegotcha.backend.repository.StayBookingRepository.class), merchantRepo), com.wegotcha.backend.support.TestStaff.none());

    private final User client = User.builder().id(1L).build();
    private final User riderUser = User.builder().id(2L).build();
    private MerchantOrder order;

    @BeforeEach
    void setUp() {
        order = MerchantOrder.builder().id(5L).client(client).status(MerchantOrderStatus.PICKED_UP)
                .paymentMethod(RiderPaymentMethod.ONLINE_PAYMENT)
                .rider(PartnerRider.builder().id(7L).user(riderUser).build()).build();
        when(merchantRepo.findById(5L)).thenReturn(Optional.of(order));
        when(currentUser.requireNonAdmin()).thenReturn(client);
        when(userRepo.findById(2L)).thenReturn(Optional.of(riderUser));
        when(reportRepo.save(any(Report.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static CreateReviewRequest rating(int n) { return new CreateReviewRequest(n, "ok", null); }

    private static CreateTargetReportRequest report() {
        return CreateTargetReportRequest.builder().reason("SCAM").note("went quiet").build();
    }

    private static int status(Runnable r) {
        return assertThrows(ResponseStatusException.class, r::run).getStatusCode().value();
    }

    @Test
    void ratingBeforeDeliveredIs409() {
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.rateRider(5L, rating(5))));
    }

    @Test
    void ratingFeedsTheRidersUserAggregateAndSecondRatingIs409() {
        order.setStatus(MerchantOrderStatus.DELIVERED);
        when(reviewRepo.findPersonal(2L)).thenReturn(List.of(
                Review.builder().rating(4).build(), Review.builder().rating(5).build()));
        service.rateRider(5L, rating(5));
        ArgumentCaptor<Review> saved = ArgumentCaptor.forClass(Review.class);
        verify(reviewRepo).save(saved.capture());
        assertEquals(Review.WorkType.MERCHANT_DELIVERY, saved.getValue().getWorkType());
        assertEquals(2L, saved.getValue().getRevieweeId());
        assertEquals(4.5, riderUser.getRatingAverage());
        assertEquals(2, riderUser.getRatingCount());

        when(reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(1L, Review.WorkType.MERCHANT_DELIVERY, 5L)).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.rateRider(5L, rating(5))));
    }

    private final User storeOwner = User.builder().id(3L).build();
    private final Merchant store = Merchant.builder().id(8L).owner(storeOwner).build();

    @Test
    void storeRatingFeedsTheStoreAndItsOwner() {
        order.setMerchant(store);
        order.setStatus(MerchantOrderStatus.DELIVERED);
        when(userRepo.findById(3L)).thenReturn(Optional.of(storeOwner));
        when(reviewRepo.findPersonal(3L)).thenReturn(List.of(Review.builder().rating(4).build()));
        when(reviewRepo.storeRatingStats(8L)).thenReturn(List.<Object[]>of(new Object[]{4.5, 2L}));

        service.rateStore(5L, rating(4));

        ArgumentCaptor<Review> saved = ArgumentCaptor.forClass(Review.class);
        verify(reviewRepo).save(saved.capture());
        assertEquals(Review.WorkType.MERCHANT_STORE, saved.getValue().getWorkType());
        assertEquals(3L, saved.getValue().getRevieweeId());
        assertEquals(4.5, store.getRatingAverage());
        assertEquals(2, store.getRatingCount());
        assertEquals(4.0, storeOwner.getRatingAverage());
    }

    @Test
    void storeRatingNeedsADeliveredOrderAndHappensOnce() {
        order.setMerchant(store);
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.rateStore(5L, rating(5))));
        order.setStatus(MerchantOrderStatus.DELIVERED);
        when(reviewRepo.existsByReviewerIdAndWorkTypeAndWorkId(1L, Review.WorkType.MERCHANT_STORE, 5L)).thenReturn(true);
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.rateStore(5L, rating(5))));
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(9L).build());
        assertEquals(HttpStatus.NOT_FOUND.value(), status(() -> service.rateStore(5L, rating(5))));
        verify(reviewRepo, never()).save(any());
    }

    @Test
    void notTheClientGets404() {
        when(currentUser.requireNonAdmin()).thenReturn(User.builder().id(9L).build());
        assertEquals(HttpStatus.NOT_FOUND.value(), status(() -> service.reportRider(5L, report())));
    }

    @Test
    void reportBeforePaymentOnOnlineOrderIs409() {
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.reportRider(5L, report())));
    }

    @Test
    void reportAfterPaymentTargetsTheRiderAndCodNeedsNoPayment() {
        order.setPaymentSubmittedAt(LocalDateTime.now());
        service.reportRider(5L, report());
        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(reportRepo).save(saved.capture());
        assertEquals("MERCHANT_ORDER", saved.getValue().getTargetKind());
        assertEquals(5L, saved.getValue().getTargetId());
        assertEquals(2L, saved.getValue().getTargetUser().getId());

        order.setPaymentSubmittedAt(null);
        order.setPaymentMethod(RiderPaymentMethod.COD);
        assertDoesNotThrow(() -> service.reportRider(5L, report()));
    }

    @Test
    void theRiderReportKeepsThePhotosOfTheChat() {
        order.setPaymentMethod(RiderPaymentMethod.COD);
        when(chat.findTop10ByThreadIdOrderByCreatedAtDescIdDesc(ChatNotificationService.deliveryThreadId(5L))).thenReturn(java.util.List.of(
                ChatMessage.builder().type("photo").body("Photo").data("{\"url\":\"https://res.cloudinary.com/x/a.jpg\"}").build()));
        when(reportRepo.save(any(Report.class))).thenAnswer(i -> i.getArgument(0));
        service.reportRider(5L, report());
        ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
        verify(reportRepo).save(saved.capture());
        assertEquals(java.util.List.of("https://res.cloudinary.com/x/a.jpg"), saved.getValue().getChatPhotos());
    }

    @Test
    void reportWithoutARiderIs409() {
        order.setPaymentMethod(RiderPaymentMethod.COD);
        order.setRider(null);
        assertEquals(HttpStatus.CONFLICT.value(), status(() -> service.reportRider(5L, report())));
    }
}
