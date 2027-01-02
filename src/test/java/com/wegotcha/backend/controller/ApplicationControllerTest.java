package com.wegotcha.backend.controller;

import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.OfferActionRequest;
import com.wegotcha.backend.repository.*;
import org.springframework.web.server.ResponseStatusException;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.ChatNotificationService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class ApplicationControllerTest {

    private static final User poster = User.builder().id(10L).firstName("Client").lastName("Cruz").build();
    private static final User gigster = User.builder().id(11L).firstName("Gigster").lastName("Reyes").build();

    private static final class Fixture {
        final ApplicationRepository applications = mock(ApplicationRepository.class);
        final JobPostRepository jobs = mock(JobPostRepository.class);
        final ApplicationAccessService access = mock(ApplicationAccessService.class);
        final ChatNotificationService notifications = mock(ChatNotificationService.class);
        final GigsterServiceRepository gigsterServices = mock(GigsterServiceRepository.class);
        final com.wegotcha.backend.service.GigCoinLedgerService ledger = mock(com.wegotcha.backend.service.GigCoinLedgerService.class);
        final com.wegotcha.backend.service.SystemSettingsService settings = mock(com.wegotcha.backend.service.SystemSettingsService.class);
        final com.wegotcha.backend.service.LowBalanceNotifier lowBalance = mock(com.wegotcha.backend.service.LowBalanceNotifier.class);
        final com.wegotcha.backend.service.BlockService blocks = mock(com.wegotcha.backend.service.BlockService.class);
        final org.springframework.context.ApplicationEventPublisher publisher = mock(org.springframework.context.ApplicationEventPublisher.class);
        final ApplicationController controller = new ApplicationController(
            applications, jobs, mock(UserRepository.class), mock(ReportRepository.class),
            mock(ReviewRepository.class), access, notifications, gigsterServices, ledger, settings, lowBalance, com.wegotcha.backend.support.TestStaff.none(), org.mockito.Mockito.mock(com.wegotcha.backend.repository.ServiceProviderRepository.class), blocks,
            new com.wegotcha.backend.service.OpenFees(mock(com.wegotcha.backend.repository.MerchantOrderRepository.class),
                mock(com.wegotcha.backend.repository.StayBookingRepository.class), jobs, settings, org.mockito.Mockito.mock(com.wegotcha.backend.repository.OwedFeeRepository.class)),
            new com.wegotcha.backend.service.ApplicationExits(applications, jobs, mock(UserRepository.class), ledger, settings, notifications), publisher, mock(com.wegotcha.backend.service.GigHappenedService.class));
        final JobPost job = JobPost.builder()
            .id(8L).title("Garden cleanup").poster(poster)
            .status(JobStatus.OPEN).isScreened(true).amount(1500.0).build();
        final Application application;

        Fixture(ApplicationStatus status) {
            when(gigsterServices.findByOwnerIdOrderBySortOrderAscIdAsc(org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.List.of());
            application = Application.builder().id(45L).job(job).applicant(gigster).status(status).build();
            when(applications.save(application)).thenReturn(application);
            when(jobs.save(job)).thenReturn(job);
            when(settings.getOrCreate()).thenReturn(SystemSettings.builder().build());
            when(jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(job));
            gigster.setGigCoins(1000);
            gigster.setIdVerifiedAt(com.wegotcha.backend.common.ManilaTime.now());
            when(jobs.findStatusById(8L)).thenAnswer(i -> job.getStatus());
        }

        /** The state after the client agreed to a 1800 quotation on a 1500 gig (budget not yet moved). */
        Fixture quotedOffer() {
            application.setQuoteAmount(1800.0);
            application.setAgreedFromAmount(1500.0);
            when(access.getApplicationForApplicantForUpdate(45L)).thenReturn(application);
            when(access.getRequestToAnswerForUpdate(45L)).thenReturn(application);
            when(access.getApplicationForPosterForUpdate(45L)).thenReturn(application);
            when(access.getApplicationForPoster(45L)).thenReturn(application);
            when(access.currentUser()).thenReturn(gigster);
            when(jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(job));
            return this;
        }

        void as(User user) {
            when(access.isPoster(application)).thenReturn(user == poster);
            when(access.isApplicant(application)).thenReturn(user == gigster);
            when(access.currentUser()).thenReturn(user);
        }
    }

    @Test
    void clientSeesWhoIsActiveOnlyWhenTheApplicantIsNamedAndNotBlocked() {
        Fixture f = new Fixture(ApplicationStatus.PENDING);
        when(f.access.getJobForPoster(8L)).thenReturn(f.job);
        when(f.applications.findByJobId(eq(8L), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(java.util.List.of(f.application)));
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("client", null, java.util.List.of()));
        com.wegotcha.backend.common.Presence.seen(11L);
        try {
            assertEquals(0, activeMinutes(f));
            f.job.setIsScreened(false); // not unlocked yet: the applicant is anonymous
            assertNull(activeMinutes(f));
            f.job.setIsScreened(true);
            when(f.blocks.blockedEitherWay(10L)).thenReturn(java.util.Set.of(11L));
            assertNull(activeMinutes(f));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    private static Integer activeMinutes(Fixture f) {
        return f.controller.byJob(8L, 0, 20).getContent().get(0).getApplicant().getActiveMinutesAgo();
    }

    @Test
    void acceptingAnInvitationJoinsTheScreeningPoolWithoutHiring() {
        Fixture f = new Fixture(ApplicationStatus.INVITED);
        when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
        when(f.access.getRequestToAnswerForUpdate(45L)).thenReturn(f.application);

        f.controller.respondInvitation(45L, Map.of("response", "accept"));

        assertEquals(ApplicationStatus.PENDING, f.application.getStatus());
        assertEquals(JobStatus.OPEN, f.job.getStatus());
        assertNull(f.job.getAcceptedApplicationId());
        verify(f.notifications).postInvitationAcceptedNotice(f.application);
    }

    private static Fixture serviceBooking(ApplicationStatus status) {
        Fixture f = new Fixture(status);
        f.job.setSourceType(GigSourceType.SERVICE);
        f.job.setTargetProviderId(3L);
        f.job.setGigPostCost(25);
        f.job.setIsScreened(false);
        when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
        when(f.access.getRequestToAnswerForUpdate(45L)).thenReturn(f.application);
        return f;
    }

    @Test
    void providerAcceptingAServiceBookingIsHiredRightAway() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);

        f.controller.respondInvitation(45L, Map.of("response", "accept"));

        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
        assertEquals(45L, f.job.getAcceptedApplicationId());
        assertEquals(1500.0, f.job.getAmount());
        verify(f.notifications).postBookingAcceptedNotice(f.application);
    }

    @Test
    void acceptingABookingCancelledAMomentAgoIsRefused() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);
        // The gig was read as OPEN, then the client's cancel (with its refund) committed first.
        when(f.jobs.findStatusById(8L)).thenReturn(JobStatus.CANCELLED);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));
        assertEquals(ApplicationStatus.INVITED, f.application.getStatus());
        assertNull(f.job.getAcceptedApplicationId());
    }

    @Test
    void acceptingACancelledServiceBookingIsRefused() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);
        f.job.setStatus(JobStatus.CANCELLED);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));
        assertEquals(ApplicationStatus.INVITED, f.application.getStatus());
    }

    @Test
    void decliningAServiceBookingTellsTheClient() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);

        f.controller.respondInvitation(45L, Map.of("response", "decline"));

        assertEquals(ApplicationStatus.REJECTED, f.application.getStatus());
        verify(f.notifications).postBookingDeclinedNotice(f.application, 25);
        assertEquals(JobStatus.CANCELLED, f.job.getStatus());
        org.junit.jupiter.api.Assertions.assertNotNull(f.job.getDeclinedAt());
        verify(f.ledger, org.mockito.Mockito.times(1)).creditUser(eq(poster), eq(25),
            eq(TransactionType.GIG_CANCEL_REFUND), any(), eq(f.job), any());
    }

    @Test
    void decliningABookingTheClientJustCancelledRefundsNothing() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);
        when(f.jobs.findStatusById(8L)).thenReturn(JobStatus.CANCELLED); // the client's cancel already refunded

        f.controller.respondInvitation(45L, Map.of("response", "decline"));

        assertEquals(ApplicationStatus.REJECTED, f.application.getStatus());
        org.mockito.Mockito.verifyNoInteractions(f.ledger);
    }

    @Test
    void decliningAGigsterBookingClosesItAndTellsTheClient() {
        Fixture f = gigsterBooking(gigster);
        when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
        when(f.access.getRequestToAnswerForUpdate(45L)).thenReturn(f.application);

        f.controller.respondInvitation(45L, Map.of("response", "decline"));

        assertEquals(JobStatus.CANCELLED, f.job.getStatus());
        verify(f.notifications).postBookingDeclinedNotice(f.application, 0);
        org.mockito.Mockito.verifyNoInteractions(f.ledger);
    }

    @Test
    void backingOutOfAnUnansweredServiceBookingAlsoRefundsTheClient() {
        Fixture f = serviceBooking(ApplicationStatus.INVITED);

        f.controller.cancel(45L, null);

        assertEquals(JobStatus.CANCELLED, f.job.getStatus());
        verify(f.ledger).creditUser(eq(poster), eq(25), eq(TransactionType.GIG_CANCEL_REFUND), any(), eq(f.job), any());
    }

    @Test
    void decliningAnInvitationToAPublicGigLeavesItOpen() {
        Fixture f = new Fixture(ApplicationStatus.INVITED);
        when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
        when(f.access.getRequestToAnswerForUpdate(45L)).thenReturn(f.application);

        f.controller.respondInvitation(45L, Map.of("response", "decline"));

        assertEquals(JobStatus.OPEN, f.job.getStatus());
        verify(f.notifications, never()).postBookingDeclinedNotice(any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void aWorkerWithoutEnoughGigCoinsIsToldTheFeeAndNotHired() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();
        gigster.setGigCoins(17);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));

        assertEquals("A 180 GigCoin system fee is charged when this gig is completed. You have 17, which is not enough to pay it.", e.getReason());
        assertEquals(ApplicationStatus.OFFERED, f.application.getStatus());
        assertEquals(JobStatus.OPEN, f.job.getStatus());
    }

    @Test
    void aWorkerWithoutAVerifiedIdCannotBeHired() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();
        gigster.setIdVerifiedAt(null);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));

        assertEquals(403, e.getStatusCode().value());
        assertTrue(e.getReason().startsWith("Verify your ID"));
        assertEquals(JobStatus.OPEN, f.job.getStatus());
    }

    @Test
    void aWorkerNeedsTheFeeForTheirOtherOpenGigsToo() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();
        when(f.jobs.findOpenGigsWithFee(gigster.getId(), 8L)).thenReturn(java.util.List.of(
            JobPost.builder().status(JobStatus.IN_PROGRESS).gigsterFee(60).build(),
            JobPost.builder().status(JobStatus.IN_PROGRESS).build())); // hired under the old flat 25
        gigster.setGigCoins(264);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));

        assertEquals("This gig's system fee is 180 GigCoins. With your other open work you need 265, and you have 264.", e.getReason());
        gigster.setGigCoins(265);
        f.controller.respondInvitation(45L, Map.of("response", "accept"));
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
        assertEquals(180, f.job.getGigsterFee()); // 10% of the agreed 1,800, not of the posted 1,500
    }

    @Test
    void aPausedWorkerCannotTakeAGig() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();
        gigster.setPausedUntil(com.wegotcha.backend.common.ManilaTime.now().plusDays(2));
        try {
            ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));
            assertTrue(e.getReason().startsWith("Your account is paused until"));
            assertEquals(JobStatus.OPEN, f.job.getStatus());
        } finally {
            gigster.setPausedUntil(null);
        }
    }

    @Test
    void aClientHiringAWorkerWithoutEnoughGigCoinsNeverSeesTheirBalance() {
        Fixture f = gigsterBooking(gigster);
        f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null));
        f.as(poster);
        gigster.setGigCoins(17);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
            () -> f.controller.acceptOffer(45L, new OfferActionRequest(1, null, null)));

        assertEquals("This gigster can't take gigs right now", e.getReason());
        assertEquals(JobStatus.OPEN, f.job.getStatus());
        verify(f.lowBalance).refused(eq(gigster), any(), any());
    }

    @Test
    void aGigWhosePosterAlreadyPaidTheOldScreeningFeeNeedsNoBalance() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();
        gigster.setGigCoins(0);
        f.job.setScreeningFeePaid(25);

        f.controller.respondInvitation(45L, Map.of("response", "accept"));

        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
    }

    /** Gigster applied asking 1800 on a 1500 gig; the current user is {@code actor}. */
    private static Fixture negotiation(User actor) {
        Fixture f = new Fixture(ApplicationStatus.SCREENING);
        f.application.propose(OfferEntry.Party.APPLICANT, 1800.0, null);
        when(f.applications.findByIdForUpdate(45L)).thenReturn(java.util.Optional.of(f.application));
        when(f.jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(f.job));
        f.as(actor);
        return f;
    }

    @Test
    void acceptingTheQuotationSendsAnOfferWithoutTouchingTheBudget() {
        Fixture f = negotiation(poster);

        f.controller.acceptOffer(45L, new OfferActionRequest(0, null, null));

        assertEquals(1500.0, f.job.getAmount());
        assertEquals(1500.0, f.application.getAgreedFromAmount());
        assertEquals(ApplicationStatus.OFFERED, f.application.getStatus());
        assertEquals(OfferStatus.ACCEPTED, f.application.getOfferStatus());
        assertEquals(JobStatus.OPEN, f.job.getStatus());
        verify(f.notifications).postOfferNotice(f.application);
    }

    @Test
    void counterOffersAlternateTurnsAndSupersedeThePreviousPrice() {
        Fixture f = negotiation(poster);

        f.controller.counterOffer(45L, new OfferActionRequest(0, 1650.0, "Pickup only"));

        assertEquals(OfferStatus.PENDING_APPLICANT, f.application.getOfferStatus());
        assertEquals(1650.0, f.application.getQuoteAmount());
        assertEquals(1, f.application.getOfferRound());
        assertEquals(OfferEntry.Status.SUPERSEDED, f.application.getOfferHistory().get(0).getStatus());
        assertEquals(1500.0, f.job.getAmount());
        // Not the poster's turn any more.
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(1, 1600.0, null)));

        f.as(gigster);
        // A stale screen still showing the opening price cannot act on it.
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(0, 1700.0, null)));
        f.controller.counterOffer(45L, new OfferActionRequest(1, 1700.0, null));

        assertEquals(OfferStatus.PENDING_POSTER, f.application.getOfferStatus());
        assertEquals(2, f.application.activeOfferId());
    }

    @Test
    void gigsterAcceptingTheCounterofferHiresAtThatPrice() {
        Fixture f = negotiation(poster);
        f.controller.counterOffer(45L, new OfferActionRequest(0, 1650.0, null));
        f.as(gigster);

        f.controller.acceptOffer(45L, new OfferActionRequest(1, null, null));

        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
        assertEquals(45L, f.job.getAcceptedApplicationId());
        assertEquals(1650.0, f.job.getAmount());
        assertEquals(OfferEntry.Status.ACCEPTED, f.application.getOfferHistory().get(1).getStatus());
        verify(f.notifications).postCounterOfferAcceptedNotice(f.application);
    }

    @Test
    void withdrawingACounterofferPutsThePreviousPriceBack() {
        Fixture f = negotiation(poster);
        f.controller.counterOffer(45L, new OfferActionRequest(0, 1650.0, null));

        f.controller.withdrawOffer(45L, new OfferActionRequest(1, null, null));

        assertEquals(OfferStatus.PENDING_POSTER, f.application.getOfferStatus());
        assertEquals(1800.0, f.application.getQuoteAmount());
        assertEquals(OfferEntry.Status.WITHDRAWN, f.application.getOfferHistory().get(1).getStatus());
        assertEquals(0, f.application.activeOfferId());
    }

    @Test
    void counterOffersStopAtTheRoundCap() {
        Fixture f = negotiation(poster);
        f.application.setOfferRound(5);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(0, 1650.0, null)));
    }

    @Test
    void sendingABudgetOfferIsBlockedWhileAPriceIsOnTheTable() {
        Fixture f = negotiation(poster);
        when(f.access.getApplicationForPoster(45L)).thenReturn(f.application);

        assertThrows(ResponseStatusException.class, () -> f.controller.accept(45L));
    }

    @Test
    void gigsterDecliningQuotationOfferLeavesThePostedBudget() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();

        f.controller.respondInvitation(45L, Map.of("response", "decline"));

        assertEquals(ApplicationStatus.REJECTED, f.application.getStatus());
        assertEquals(1500.0, f.job.getAmount());
        assertNull(f.application.getAgreedFromAmount());
    }

    @Test
    void gigsterWithdrawingQuotationOfferLeavesThePostedBudget() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();

        f.controller.cancel(45L, null);

        assertEquals(ApplicationStatus.CANCELLED, f.application.getStatus());
        assertEquals(1500.0, f.job.getAmount());
        assertNull(f.application.getAgreedFromAmount());
    }

    @Test
    void clientRetractingQuotationOfferLeavesThePostedBudget() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();

        f.controller.decline(45L);

        assertEquals(ApplicationStatus.REJECTED, f.application.getStatus());
        assertEquals(1500.0, f.job.getAmount());
        assertNull(f.application.getAgreedFromAmount());
        verify(f.notifications, never()).postOfferEndedNotice(any(), anyBoolean());
    }

    @Test
    void gigsterAcceptingQuotationOfferMovesTheBudgetAndKeepsItPermanent() {
        Fixture f = new Fixture(ApplicationStatus.OFFERED).quotedOffer();

        f.controller.respondInvitation(45L, Map.of("response", "accept"));

        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
        assertEquals(45L, f.job.getAcceptedApplicationId());
        assertEquals(1800.0, f.job.getAmount());
        verify(f.notifications).postOfferAcceptedNotice(f.application);

        // A withdrawal after acceptance must not revert the agreed price.
        f.controller.cancel(45L, null);

        assertEquals(ApplicationStatus.CANCELLED, f.application.getStatus());
        assertEquals(JobStatus.CANCELLED, f.job.getStatus());
        assertEquals(1800.0, f.job.getAmount());
    }

    @Test
    void posterAcceptingSendsAnOfferAndLeavesTheGigOpen() {
        Fixture f = new Fixture(ApplicationStatus.SCREENING);
        when(f.access.getApplicationForPoster(45L)).thenReturn(f.application);
        when(f.access.currentUser()).thenReturn(poster);
        when(f.jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(f.job));

        f.controller.accept(45L);

        assertEquals(ApplicationStatus.OFFERED, f.application.getStatus());
        assertEquals(JobStatus.OPEN, f.job.getStatus());
        assertNull(f.job.getAcceptedApplicationId());
        verify(f.notifications).postOfferNotice(f.application);
    }

    /** A Gigster booking: direct gig for a named gigster, booker's price 1500, gigster still INVITED. */
    private static Fixture gigsterBooking(User actor) {
        Fixture f = new Fixture(ApplicationStatus.INVITED);
        f.job.setTargetGigsterId(11L);
        f.job.setSourceType(GigSourceType.STANDARD);
        f.job.setIsNegotiable(true);
        when(f.applications.findByIdForUpdate(45L)).thenReturn(java.util.Optional.of(f.application));
        when(f.jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(f.job));
        f.as(actor);
        return f;
    }

    @Test
    void gigsterCannotCounterAFixedPriceBooking() {
        Fixture f = gigsterBooking(gigster);
        f.job.setIsNegotiable(false);
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null)));
    }

    @Test
    void gigsterCountersABookingAndTheBookersPriceIsSeededAsTheFirstOffer() {
        Fixture f = gigsterBooking(gigster);

        f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, "Materials extra"));

        assertEquals(OfferStatus.PENDING_POSTER, f.application.getOfferStatus());
        assertEquals(1800.0, f.application.getQuoteAmount());
        assertEquals(2, f.application.getOfferHistory().size());
        assertEquals(1500.0, f.application.getOfferHistory().get(0).getAmount());
        assertEquals(OfferEntry.Party.POSTER, f.application.getOfferHistory().get(0).getSenderRole());
        assertEquals(OfferEntry.Status.SUPERSEDED, f.application.getOfferHistory().get(0).getStatus());
        assertEquals(1, f.application.getOfferRound());
        assertEquals(ApplicationStatus.INVITED, f.application.getStatus());
        assertEquals(1500.0, f.job.getAmount());
    }

    @Test
    void gigsterCannotCounterABookingAtTheBookersOwnPrice() {
        Fixture f = gigsterBooking(gigster);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(null, 1500.0, null)));
    }

    @Test
    void bookerAcceptingTheGigstersCounterHiresDirectlyAtThatPrice() {
        Fixture f = gigsterBooking(gigster);
        f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null));
        f.as(poster);

        f.controller.acceptOffer(45L, new OfferActionRequest(1, null, null));

        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
        assertEquals(45L, f.job.getAcceptedApplicationId());
        assertEquals(1800.0, f.job.getAmount());
        assertEquals(OfferStatus.ACCEPTED, f.application.getOfferStatus());
        verify(f.notifications).postCounterOfferAcceptedNotice(f.application);
    }

    @Test
    void bookerCountersBackAndGigsterAcceptsAndIsHired() {
        Fixture f = gigsterBooking(gigster);
        f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null));
        f.as(poster);
        f.controller.counterOffer(45L, new OfferActionRequest(1, 1650.0, null));
        assertEquals(OfferStatus.PENDING_APPLICANT, f.application.getOfferStatus());
        f.as(gigster);

        f.controller.acceptOffer(45L, new OfferActionRequest(2, null, null));

        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
        assertEquals(1650.0, f.job.getAmount());
        assertEquals(JobStatus.IN_PROGRESS, f.job.getStatus());
    }

    @Test
    void gigsterBookingCounterRejectsStaleOfferAndOutOfTurnAndRoundCap() {
        Fixture f = gigsterBooking(gigster);
        f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null));
        // gigster's own price is pending: not their turn
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(1, 1900.0, null)));
        f.as(poster);
        // stale id
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(0, 1600.0, null)));
        f.application.setOfferRound(5);
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(1, 1600.0, null)));
    }

    @Test
    void gigsterCannotSeedACounterTwiceOrAcceptBeforeAnyOfferExists() {
        Fixture f = gigsterBooking(gigster);
        assertThrows(ResponseStatusException.class,
            () -> f.controller.acceptOffer(45L, new OfferActionRequest(null, null, null)));
    }

    @Test
    void outsiderCannotNegotiateAGigsterBooking() {
        Fixture f = gigsterBooking(null);
        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null)));
    }

    @Test
    void providerPackageBookingRejectsCounters() {
        Fixture f = new Fixture(ApplicationStatus.INVITED);
        f.job.setTargetProviderId(3L);
        f.job.setSourceType(GigSourceType.SERVICE);
        when(f.applications.findByIdForUpdate(45L)).thenReturn(java.util.Optional.of(f.application));
        when(f.jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(f.job));
        f.as(gigster);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null)));
    }

    @Test
    void ordinaryInvitedApplicationRejectsCounters() {
        Fixture f = new Fixture(ApplicationStatus.INVITED);
        when(f.applications.findByIdForUpdate(45L)).thenReturn(java.util.Optional.of(f.application));
        when(f.jobs.findByIdForUpdate(8L)).thenReturn(java.util.Optional.of(f.job));
        f.as(gigster);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(null, 1800.0, null)));
    }

    @Test
    void standardGigStillBlocksPosterUntilScreened() {
        Fixture f = negotiation(poster);
        f.job.setIsScreened(false);

        assertThrows(ResponseStatusException.class,
            () -> f.controller.counterOffer(45L, new OfferActionRequest(0, 1650.0, null)));
    }

    @Test
    void anOldScreenCannotWithdrawFromAFinishedGig() {
        Fixture f = new Fixture(ApplicationStatus.ACCEPTED);
        when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
        f.job.setStatus(JobStatus.COMPLETED);
        assertThrows(ResponseStatusException.class, () -> f.controller.cancel(45L, null));
        assertEquals(JobStatus.COMPLETED, f.job.getStatus());
        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
    }

    @Test
    void anOldScreenCannotDeclineSomeoneWhoWasHired() {
        Fixture f = new Fixture(ApplicationStatus.ACCEPTED);
        f.job.setIsScreened(true);
        when(f.access.getApplicationForPosterForUpdate(45L)).thenReturn(f.application);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> f.controller.decline(45L)).getStatusCode().value());
        assertEquals(ApplicationStatus.ACCEPTED, f.application.getStatus());
    }

    @Test
    void acceptingAnOfferOrInviteOnAGigCancelledAMomentAgoIsRefused() {
        for (ApplicationStatus status : new ApplicationStatus[] {ApplicationStatus.OFFERED, ApplicationStatus.INVITED}) {
            Fixture f = new Fixture(status);
            when(f.access.getApplicationForApplicantForUpdate(45L)).thenReturn(f.application);
            when(f.access.getRequestToAnswerForUpdate(45L)).thenReturn(f.application);
            when(f.jobs.findStatusById(8L)).thenReturn(JobStatus.CANCELLED);
            assertThrows(ResponseStatusException.class, () -> f.controller.respondInvitation(45L, Map.of("response", "accept")));
            assertEquals(status, f.application.getStatus());
            assertNull(f.job.getAcceptedApplicationId());
        }
    }
}
