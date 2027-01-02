package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.ApplicationMapper;
import com.wegotcha.backend.repository.*;
import com.wegotcha.backend.service.ApplicationAccessService;
import com.wegotcha.backend.service.ChatNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/applications")
@RequiredArgsConstructor
public class ApplicationController {
    private final ApplicationRepository appRepo;
    private final JobPostRepository jobRepo;
    private final UserRepository userRepo;
    private final ReportRepository reportRepo;
    private final ReviewRepository reviewRepo;
    private final ApplicationAccessService accessService;
    private final ChatNotificationService chatNotificationService;
    private final GigsterServiceRepository gigsterServiceRepository;
    private final com.wegotcha.backend.service.GigCoinLedgerService ledger;
    private final com.wegotcha.backend.service.SystemSettingsService settings;
    private final com.wegotcha.backend.service.LowBalanceNotifier lowBalance;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.repository.ServiceProviderRepository providerRepo;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.OpenFees openFees;
    private final com.wegotcha.backend.service.ApplicationExits exits;
    private final org.springframework.context.ApplicationEventPublisher publisher;
    private final com.wegotcha.backend.service.GigHappenedService happenedService;

    @GetMapping("/mine")
    public Page<ApplicationDTO> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        User me = accessService.currentUser();
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(size, 50), Sort.by(Sort.Order.desc("createdAt")));
        Page<ApplicationDTO> mine = appRepo.findByApplicantId(me.getId(), pageable).map(a -> withDistance(a, toDto(a), me));
        com.wegotcha.backend.mapper.BookedMapper.fill(mine.getContent().stream().map(ApplicationDTO::getJob).toList(),
            false, userRepo, gigsterServiceRepository, providerRepo);
        return mine;
    }

    /** One provider's bookings, for its owner or staff. shortcut: the 100 newest only, page it when a provider has more open at once. */
    @GetMapping("/provider/{providerId}")
    @Transactional(readOnly = true)
    public List<ApplicationDTO> byProvider(@PathVariable Long providerId) {
        User me = accessService.currentUser();
        ServiceProvider p = providerRepo.findById(providerId).orElseThrow();
        if (staff.actFor(me, BusinessKind.SERVICE, providerId, p.getOwner(), false) == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "You do not work for this service");
        }
        List<ApplicationDTO> bookings = appRepo.findByJobSourceTypeAndJobTargetProviderIdOrderByIdDesc(GigSourceType.SERVICE, providerId, PageRequest.of(0, 100))
            .stream().map(a -> forStaff(a, withDistance(a, toDto(a), me))).toList();
        com.wegotcha.backend.mapper.BookedMapper.fill(bookings.stream().map(ApplicationDTO::getJob).toList(),
            false, userRepo, gigsterServiceRepository, providerRepo);
        return bookings;
    }

    /** How far the work is from the person reading their own requests. */
    private static ApplicationDTO withDistance(Application a, ApplicationDTO dto, User me) {
        dto.getJob().setDistanceKm(com.wegotcha.backend.common.GeoUtil.approxKm(
            me.getHomeLat(), me.getHomeLng(), a.getJob().getLocationLat(), a.getJob().getLocationLng()));
        return dto;
    }

    /** Staff never get the owner's number or GCash. */
    private ApplicationDTO forStaff(Application a, ApplicationDTO dto) {
        if (accessService.isStaffFor(a)) dto.setApplicantContact(null);
        return dto;
    }

    @GetMapping("/job/{jobId}")
    public Page<ApplicationDTO> byJob(@PathVariable Long jobId,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        JobPost job = accessService.getJobForPoster(jobId);
        boolean locked = job.getSourceType() != GigSourceType.SERVICE && !Boolean.TRUE.equals(job.getIsScreened());
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(size, 50), Sort.by(Sort.Order.desc("createdAt")));
        java.util.Set<Long> blocked = blockService.blockedEitherWay(job.getPoster().getId());
        return appRepo.findByJobId(jobId, pageable).map(a -> {
            ApplicationDTO dto = toDto(a);
            if (blocked.contains(a.getApplicant().getId())) dto.getApplicant().setActiveMinutesAgo(null);
            return locked ? redactBeforeScreening(dto) : dto;
        });
    }

    /** Before screening is unlocked the poster sees counter offers and track record, not who the applicant is. */
    private static ApplicationDTO redactBeforeScreening(ApplicationDTO dto) {
        ApplicantDTO u = dto.getApplicant();
        u.setId(null);          // would lead to the public profile (name, photo)
        u.setFullName("Applicant");
        u.setAvatarUrl(null);
        u.setActiveMinutesAgo(null); // could be matched with a gigster who is active now
        dto.setPitch(null);     // free text, may contain phone numbers or social handles
        dto.getOfferHistory().forEach(e -> e.setNote(null)); // same for offer notes
        dto.setApplicantContact(null);
        dto.setPosterContact(null);
        return dto;
    }

    private ApplicationDTO toDto(Application a) {
        ApplicationDTO dto = ApplicationMapper.toDto(a);
        dto.getApplicant().setSkills(com.wegotcha.backend.mapper.GigsterServiceMapper.skillNames(
            gigsterServiceRepository.findByOwnerIdOrderBySortOrderAscIdAsc(a.getApplicant().getId())));
        return dto;
    }

    @Transactional
    @PostMapping("/{id}/screen")
    public ApplicationDTO screen(@PathVariable Long id) {
        Application a = accessService.getApplicationForPoster(id);
        requireScreeningUnlocked(a.getJob());
        if (a.getStatus() != ApplicationStatus.PENDING
                && a.getStatus() != ApplicationStatus.INVITED
                && a.getStatus() != ApplicationStatus.SCREENING) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This application can no longer be screened");
        }
        a.setStatus(ApplicationStatus.SCREENING); appRepo.save(a);
        return toDto(a);
    }

@Transactional
    @PostMapping("/{id}/accept")
    public ApplicationDTO accept(@PathVariable Long id) {
        Application a = accessService.getApplicationForPoster(id);
        JobPost j = jobRepo.findByIdForUpdate(a.getJob().getId()).orElseThrow();
        requireScreeningUnlocked(j);
        if (j.getAcceptedApplicationId() != null && !j.getAcceptedApplicationId().equals(a.getId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This gig already has an accepted gigster");
        }
        if (j.getStatus() != JobStatus.OPEN) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This gig can no longer be accepted");
        }
        if (a.getStatus() != ApplicationStatus.SCREENING && a.getStatus() != ApplicationStatus.PENDING) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "This application can no longer be accepted");
        }
        if (a.getOfferStatus() == OfferStatus.PENDING_POSTER || a.getOfferStatus() == OfferStatus.PENDING_APPLICANT) {
            throw conflict("A price is still being negotiated. Accept it or send a counteroffer instead.");
        }
        // Two-way accept: the poster's accept is an offer. The gigster confirms in
        // /respond-invitation, which sets ACCEPTED and moves the gig to IN_PROGRESS.
        a.setStatus(ApplicationStatus.OFFERED);
        appRepo.save(a);
        chatNotificationService.postOfferNotice(a);
        return toDto(a);
    }

    /**
     * The party whose turn it is accepts the price on the table.
     * Poster accepting the gigster's price sends the usual hire offer (OFFERED); the price only becomes
     * the budget when the gigster confirms in respondInvitation, so a dead offer leaves the budget untouched.
     * Gigster accepting the poster's counteroffer hires them at that price right away: the poster already offered it.
     */
    @Transactional
    @PostMapping("/{id}/accept-offer")
    public ApplicationDTO acceptOffer(@PathVariable Long id, @RequestBody OfferActionRequest body) {
        Negotiation n = lockNegotiation(id, body, true, false);
        Application a = n.application();
        a.closeOffer(OfferEntry.Status.ACCEPTED);
        if (n.role() == OfferEntry.Party.POSTER && isGigsterBooking(n.job())) {
            // A direct booking has no applicant pool to choose from: the booker taking the gigster's price hires them.
            hire(a, n.job(), a.getQuoteAmount());
            chatNotificationService.postCounterOfferAcceptedNotice(a);
        } else if (n.role() == OfferEntry.Party.POSTER) {
            // Remember the budget the agreed price replaces: restored if this offer dies before the gigster accepts.
            a.setAgreedFromAmount(n.job().getAmount());
            a.setStatus(ApplicationStatus.OFFERED);
            appRepo.save(a);
            chatNotificationService.postOfferNotice(a);
        } else {
            hire(a, n.job(), a.getQuoteAmount());
            chatNotificationService.postCounterOfferAcceptedNotice(a);
        }
        return toDto(a);
    }

    /** The party whose turn it is answers with a new price. Capped at MAX_OFFER_ROUNDS counteroffers. */
    @Transactional
    @PostMapping("/{id}/counter-offer")
    public ApplicationDTO counterOffer(@PathVariable Long id, @RequestBody OfferActionRequest body) {
        Negotiation n = lockNegotiation(id, body, true, true);
        Application a = n.application();
        if (isGigsterBooking(n.job()) && !Boolean.TRUE.equals(n.job().getIsNegotiable())) {
            throw conflict("This booking is at a fixed price.");
        }
        int round = a.getOfferRound() != null ? a.getOfferRound() : 0;
        if (round >= ApplicationMapper.MAX_OFFER_ROUNDS) {
            throw conflict("Counteroffer limit reached. Accept or decline the current price.");
        }
        double amount = validOfferAmount(body.amount(), settings.getMinGigRate());
        if (a.getQuoteAmount() != null && amount == a.getQuoteAmount()) {
            throw badRequest("That is already the price on the table. Accept it instead.");
        }
        String note = body.note() == null || body.note().isBlank() ? null : body.note().trim();
        if (note != null && note.length() > 500) throw badRequest("Note must be 500 characters or fewer");
        a.setOfferRound(round + 1);
        a.propose(n.role(), amount, note);
        appRepo.save(a);
        chatNotificationService.postCounterOfferNotice(a);
        return toDto(a);
    }

    /** Takes back your own pending counteroffer; the other party's previous price is back on the table. */
    @Transactional
    @PostMapping("/{id}/withdraw-offer")
    public ApplicationDTO withdrawOffer(@PathVariable Long id, @RequestBody OfferActionRequest body) {
        Negotiation n = lockNegotiation(id, body, false, false);
        if (!n.application().withdrawOffer()) {
            throw conflict("There is no earlier price to go back to. Withdraw the application instead.");
        }
        appRepo.save(n.application());
        return toDto(n.application());
    }

    private record Negotiation(Application application, JobPost job, OfferEntry.Party role) {}

    /**
     * Locks the application, then the gig (same order as cancel), and checks that the negotiation is open,
     * that the caller may act (myTurn: they are the receiver; otherwise: they sent the pending price)
     * and that the offer they saw is still the one on the table.
     */
    private Negotiation lockNegotiation(Long id, OfferActionRequest body, boolean myTurn, boolean allowSeed) {
        Application a = appRepo.findByIdForUpdate(id).orElseThrow(() ->
            new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        OfferEntry.Party role;
        if (accessService.isPoster(a)) role = OfferEntry.Party.POSTER;
        else if (accessService.isApplicant(a)) role = OfferEntry.Party.APPLICANT;
        else throw new org.springframework.web.server.ResponseStatusException(
            org.springframework.http.HttpStatus.FORBIDDEN, "Only the poster or the applicant can negotiate");
        JobPost job = jobRepo.findByIdForUpdate(a.getJob().getId()).orElseThrow();
        if (job.getStatus() != JobStatus.OPEN
                || (job.getAcceptedApplicationId() != null && !job.getAcceptedApplicationId().equals(a.getId()))) {
            throw conflict("This gig is no longer available");
        }
        if (role == OfferEntry.Party.POSTER) requireScreeningUnlocked(job);
        boolean bookingOpen = a.getStatus() == ApplicationStatus.INVITED && isGigsterBooking(job);
        if (a.getStatus() != ApplicationStatus.PENDING && a.getStatus() != ApplicationStatus.SCREENING && !bookingOpen) {
            throw conflict("This application is no longer open for negotiation");
        }
        // The gigster's first counter on a booking: the booker's price is the opening offer.
        if (allowSeed && bookingOpen && role == OfferEntry.Party.APPLICANT
                && a.activeOfferId() == null && a.getOfferStatus() == null && job.getAmount() != null) {
            a.propose(OfferEntry.Party.POSTER, job.getAmount(), null);
            if (body != null && body.offerId() == null) body = new OfferActionRequest(0, body.amount(), body.note());
        }
        OfferStatus s = a.getOfferStatus();
        if (s != OfferStatus.PENDING_POSTER && s != OfferStatus.PENDING_APPLICANT) {
            throw conflict("There is no price waiting for a reply");
        }
        OfferEntry.Party receiver = s == OfferStatus.PENDING_POSTER ? OfferEntry.Party.POSTER : OfferEntry.Party.APPLICANT;
        if (myTurn != (role == receiver)) {
            throw conflict(myTurn ? "Waiting for the other side to reply to your price" : "Only the sender can withdraw this price");
        }
        if (body == null || body.offerId() == null || !body.offerId().equals(a.activeOfferId())) {
            throw conflict("This offer has changed. Refresh to see the latest price.");
        }
        return new Negotiation(a, job, role);
    }

    /** Direct booking of one gigster from their profile (not a provider package, not an invited applicant). */
    private static boolean isGigsterBooking(JobPost job) {
        return job.getTargetGigsterId() != null && job.getSourceType() != GigSourceType.SERVICE;
    }

    private static double validOfferAmount(Double raw, int min) {
        if (raw == null || !Double.isFinite(raw) || raw < Math.max(1, min) || raw > 1_000_000) {
            throw badRequest("The price must be between ₱" + Math.max(1, min) + " and ₱1,000,000");
        }
        return Math.round(raw * 100) / 100.0;
    }

    private static org.springframework.web.server.ResponseStatusException conflict(String message) {
        return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT, message);
    }

    private static org.springframework.web.server.ResponseStatusException badRequest(String message) {
        return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, message);
    }

    /** Hires the gigster: one accepted application per gig, enforced by the caller holding the gig lock. */
    private void hire(Application a, JobPost job, Double agreedPrice) {
        if (com.wegotcha.backend.common.CurrentUser.paused(job.getPoster())) throw conflict("This client can't hire right now");
        if (com.wegotcha.backend.common.CurrentUser.suspended(a.getApplicant())) throw conflict("This person can't take gigs right now");
        if (a.getApplicant().getId().equals(job.getPoster().getId())) throw conflict("You can't be hired for your own gig");
        requireWorkerMayStart(a, job);
        if (openFees.owed(a.getApplicant().getId()) > 0) {
            if (!accessService.isPoster(a)) openFees.requireNothingOwed(a.getApplicant().getId());
            lowBalance.refused(a.getApplicant(), "gigs", "A client tried to hire you");
            throw conflict("This gigster can't take gigs right now");
        }
        requireWorkerCanPayFee(a, job, agreedPrice != null ? agreedPrice : job.getAmount());
        a.setStatus(ApplicationStatus.ACCEPTED);
        if (agreedPrice != null) {
            job.setAmount(agreedPrice);
            com.wegotcha.backend.service.ApplicationExits.syncServiceFee(job);
        }
        a.setAgreedFromAmount(null);
        appRepo.save(a);
        job.setAcceptedApplicationId(a.getId());
        job.setStatus(JobStatus.IN_PROGRESS);
        job.setUpdatedAt(ManilaTime.now());
        jobRepo.save(job);
        // Their own status stays as it is: changing it here would lock their row after the gig, the other way around from cancel().
        appRepo.findByJobId(job.getId()).stream()
            .filter(other -> !other.getId().equals(a.getId()) && other.getStatus() != ApplicationStatus.INVITED && !ended(other))
            .forEach(chatNotificationService::postNotChosenNotice);
        if (job.getScheduledAt() != null) {
            jobRepo.findHiredBetween(a.getApplicant().getId(), job.getScheduledAt().minusHours(2), job.getScheduledAt().plusHours(2), job.getId())
                .stream().findFirst().ifPresent(other -> chatNotificationService.postGigsCloseTogether(a, other));
        }
    }

    /** Nobody paused starts new work. Stores and service providers have their ID checked when they create their profile, so ones from before the ID check keep working. */
    private void requireWorkerMayStart(Application a, JobPost job) {
        User worker = a.getApplicant();
        if (com.wegotcha.backend.common.CurrentUser.paused(worker) && accessService.isPoster(a)) throw conflict("This gigster can't take gigs right now");
        com.wegotcha.backend.common.CurrentUser.requireNotPaused(worker);
        if (job.getSourceType() == GigSourceType.SERVICE || job.getSourceType() == GigSourceType.MERCHANT) return;
        if (worker.getIdVerifiedAt() == null && accessService.isPoster(a)) {
            lowBalance.idNeeded(worker, "A client tried to hire you");
            throw conflict("This gigster can't take gigs right now");
        }
        com.wegotcha.backend.common.CurrentUser.requireIdVerified(worker);
    }

    /**
     * The gigster pays a percent of the agreed price when the gig is completed (JobCompletionService.chargeGigsterFee), so their balance must cover it
     * for this gig and every other open one.
     * shortcut: the worker is not locked, so two hires in the same instant can both pass; lock the user row if that happens.
     */
    private void requireWorkerCanPayFee(Application a, JobPost job, Double price) {
        if (job.getSourceType() == GigSourceType.SERVICE || job.getSourceType() == GigSourceType.MERCHANT) return;
        if (job.getScreeningFeePaid() != null && job.getScreeningFeePaid() > 0) return;
        SystemSettings s = settings.getOrCreate();
        int fee = com.wegotcha.backend.service.ServiceFee.amount(price == null ? 0 : price, s.getGigsterFeePercent());
        User worker = a.getApplicant();
        int balance = worker.getGigCoins() == null ? 0 : worker.getGigCoins();
        long required = fee + openFees.of(worker.getId(), job.getId());
        if (balance >= required) {
            job.setGigsterFee(fee); // hire() saves the gig
            job.setGigsterFeePercent(com.wegotcha.backend.service.ServiceFee.percent(s.getGigsterFeePercent()));
            return;
        }
        if (accessService.isPoster(a)) {
            lowBalance.refused(worker, "gigs", "A client tried to hire you");
            throw conflict("This gigster can't take gigs right now");
        }
        throw conflict(required == fee
                ? "A " + fee + " GigCoin system fee is charged when this gig is completed. You have " + balance
                        + ", which is not enough to pay it."
                : "This gig's system fee is " + fee + " GigCoins. With your other open work you need "
                        + required + ", and you have " + balance + ".");
    }

    @Transactional
    @PostMapping("/{id}/decline")
    public ApplicationDTO decline(@PathVariable Long id) {
        Application a = accessService.getApplicationForPosterForUpdate(id);
        JobPost job = jobRepo.findByIdForUpdate(a.getJob().getId()).orElseThrow();
        requireScreeningUnlocked(job);
        // An old screen can still show Decline for someone who was hired or left meanwhile.
        if (a.getStatus() == ApplicationStatus.ACCEPTED || ended(a)) throw conflict("This application can no longer be declined");
        a.setStatus(ApplicationStatus.REJECTED);
        a.closeOffer(OfferEntry.Status.REJECTED);
        exits.restoreBudget(a, job);
        appRepo.save(a);
        exits.decrementApplicantCount(job);
        return toDto(a);
    }

@Transactional
    @PostMapping("/{id}/cancel")
    public ApplicationDTO cancel(@PathVariable Long id, @RequestBody(required = false) com.wegotcha.backend.dto.CancelStayRequest body) {
        Application a = accessService.getApplicationForApplicantForUpdate(id);
        boolean wasAccepted = a.getStatus() == ApplicationStatus.ACCEPTED;
        JobPost job = jobRepo.findByIdForUpdate(a.getJob().getId()).orElseThrow();
        // An old screen can still show Withdraw after the gig was completed or cancelled.
        JobStatus now = jobRepo.findStatusById(job.getId());
        if (ended(a) || now == JobStatus.COMPLETED || now == JobStatus.CANCELLED) {
            throw conflict(now == JobStatus.COMPLETED ? "This gig is already completed" : "This application is already closed");
        }
        if (wasAccepted && job.waitsForAnswer()) throw conflict("This gig is being checked, so you can't leave it now");
        if (wasAccepted && job.getFirstDoneAt() != null) throw conflict("You said the work is done, so you can't leave this gig. If something is wrong, tell the client in chat.");
        // Same rules as the client who cancels after the arrival or the start. An app from before this sends no body or a null reason.
        boolean arrived = wasAccepted && job.getArrivedAt() != null, unused = wasAccepted && job.startedUnused();
        if (unused && body != null && body.getReason() != null && body.getReason().isBlank()) throw badRequest("The start time passed. Write why you are leaving.");
        String reason = !(arrived || unused) || body == null || body.getReason() == null ? "" : body.getReason().trim();
        if (arrived && body != null && reason.isEmpty()) throw badRequest("You already arrived. Write why you are leaving.");
        if (reason.length() > 300) throw badRequest("The reason must be 300 characters or fewer");
        if (!wasAccepted) {
            exits.withdrawOpen(a, job);
        } else {
            a.setStatus(ApplicationStatus.CANCELLED);
            a.closeOffer(OfferEntry.Status.WITHDRAWN);
            appRepo.save(a);
            exits.decrementApplicantCount(job);
            // Mark the gig as cancelled (by the gigster). Do NOT reopen for other applicants.
            // The client can report the gigster; an admin decides
            // (StrikeService). Keep acceptedApplicationId so the
            // client's report targets this gigster.
            job.setStatus(JobStatus.CANCELLED);
            job.setCancelledById(a.getApplicant().getId());
            job.setUpdatedAt(ManilaTime.now());
            jobRepo.save(job);
            if (unused) happenedService.codeUnused(job, a, ManilaTime.now());
            // Notify the client via a system message in the application's chat thread.
            chatNotificationService.postWithdrawalNotice(a.getId(), accessService.currentUser(), job.getPoster(), job.getTitle(), reason);
            if (arrived) {
                publisher.publishEvent(new com.wegotcha.backend.service.AdminAlerts.Alert(a.getApplicant().getId(), "Left after arrival",
                    "left \"" + job.getTitle() + "\" after arriving. Reason: " + (reason.isEmpty() ? "none given" : reason), "/admin?tab=gigs", "late-withdraw:" + a.getId()));
            }
        }
        return toDto(a);
    }

    @Transactional
    @PostMapping("/{id}/invite")
    public ApplicationDTO invite(@PathVariable Long id) {
        Application a = accessService.getApplicationForPoster(id);
        requireScreeningUnlocked(a.getJob());
        if (a.getStatus() != ApplicationStatus.PENDING) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Can only invite pending applications");
        }
        a.setStatus(ApplicationStatus.INVITED);
        appRepo.save(a);
        chatNotificationService.postInvitationNotice(
            a.getId(), a.getJob().getId(), accessService.currentUser(), a.getApplicant(), a.getJob().getTitle());
        return toDto(a);
    }

    @Transactional
    @PostMapping("/{id}/respond-invitation")
    public ApplicationDTO respondInvitation(@PathVariable Long id, @RequestBody java.util.Map<String, String> body) {
        Application a = accessService.getRequestToAnswerForUpdate(id);
        // INVITED = invited to apply (accepting joins the applicant pool);
        // OFFERED = poster picked this gigster (accepting hires them).
        boolean isOffer = a.getStatus() == ApplicationStatus.OFFERED;
        if (a.getStatus() != ApplicationStatus.INVITED && !isOffer) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "Only a pending invitation or offer can be answered");
        }
        String response = body != null ? body.get("response") : null;
        JobPost gig = a.getJob();
        // The client already picked this provider and package, so there is no pool to screen: accepting hires.
        boolean serviceBooking = !isOffer && gig.getSourceType() == GigSourceType.SERVICE && gig.getTargetProviderId() != null;
        if ("accept".equalsIgnoreCase(response)) {
            // Locked: the client may be cancelling (and getting refunded) or hiring someone else at this very moment.
            jobRepo.findByIdForUpdate(gig.getId());
            if (jobRepo.findStatusById(gig.getId()) != JobStatus.OPEN) {
                throw conflict(serviceBooking ? "This booking is no longer available" : "This gig is no longer available");
            }
        }
        if (serviceBooking && "accept".equalsIgnoreCase(response)) {
            hire(a, gig, null);
            chatNotificationService.postBookingAcceptedNotice(a);
        } else if ("accept".equalsIgnoreCase(response) && !isOffer) {
            requireWorkerMayStart(a, gig);
            a.setStatus(ApplicationStatus.PENDING);
            appRepo.save(a);
            chatNotificationService.postInvitationAcceptedNotice(a);
        } else if ("accept".equalsIgnoreCase(response)) {
            requireScreeningUnlocked(gig);
            // The agreed quotation price becomes the budget only now that the gigster accepted.
            hire(a, gig, a.getAgreedFromAmount() != null ? a.getQuoteAmount() : null);
            chatNotificationService.postOfferAcceptedNotice(a);
        } else if ("decline".equalsIgnoreCase(response)) {
            JobPost job = jobRepo.findByIdForUpdate(gig.getId()).orElse(gig);
            // The gig was read before the lock: if the client cancelled meanwhile, never write the old copy back.
            boolean open = jobRepo.findStatusById(gig.getId()) == JobStatus.OPEN;
            boolean budgetRestored = open && exits.restoreBudget(a, job);
            a.setStatus(ApplicationStatus.REJECTED);
            appRepo.save(a);
            if (open) exits.decrementApplicantCount(job);
            if (!exits.closeDeclinedBooking(a, job) && budgetRestored) chatNotificationService.postOfferEndedNotice(a, true);
        } else {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "response must be 'accept' or 'decline'");
        }
        if (accessService.isStaffFor(a)) {
            staff.log(accessService.currentUser(), BusinessKind.SERVICE, gig.getTargetProviderId(), a.getApplicant(),
                ("accept".equalsIgnoreCase(response) ? "Accepted" : "Declined") + " the booking \"" + gig.getTitle() + "\"");
        }
        return forStaff(a, toDto(a));
    }

@Transactional
    @PostMapping("/{id}/report-no-show")
    public ApplicationDTO reportNoShow(@PathVariable Long id, @jakarta.validation.Valid @RequestBody(required = false) NoShowReportRequest req) {
        Application a = accessService.getApplicationForApplicant(id);
        User u = accessService.currentUser();
        if (a.getReportId() != null) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "A report already exists for this gig");
        }
        // Someone who only applied, or who left the gig, has nobody to report.
        if (a.getStatus() != ApplicationStatus.ACCEPTED || !a.getId().equals(a.getJob().getAcceptedApplicationId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the person hired for this gig can report it");
        }
        // The client can cancel after accepting; the gigster still needs to be able to report that.
        com.wegotcha.backend.service.ReportService.requireNoShowReportable(a.getJob(), u.getId());
        // Create report
        Report r = Report.builder()
            .reporter(u)
            .targetUser(a.getJob().getPoster())
            .job(a.getJob())
            .application(a)
            .reason(com.wegotcha.backend.service.ReportService.noShowReason(a.getJob(), req, "gigster"))
            .note(com.wegotcha.backend.service.ReportService.noShowNote(req))
            .status(ReportStatus.PENDING)
            .reportedAt(ManilaTime.now())
            .appealDeadline(ManilaTime.now().plusHours(24))
            .build();
        reportRepo.save(r);
        // Update application with report info
        a.setReportId(r.getId());
        a.setReportedByMe(true);
        appRepo.save(a);
        chatNotificationService.postReportNotice(r, "Gigster");
        return toDto(a);
    }

    /** "I was not paid": the gig and its fee wait for an admin (StrikeService). Once per gig. */
    @Transactional
    @PostMapping("/{id}/report-not-paid")
    public ApplicationDTO reportNotPaid(@PathVariable Long id, @jakarta.validation.Valid @RequestBody(required = false) NoShowReportRequest req) {
        Application a = accessService.getApplicationForApplicantForUpdate(id);
        JobPost job = jobRepo.findByIdForUpdate(a.getJob().getId()).orElseThrow();
        if (a.getStatus() != ApplicationStatus.ACCEPTED || !a.getId().equals(job.getAcceptedApplicationId())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Only the person hired for this gig can report it");
        }
        if (job.getNotPaidReportedAt() != null) throw conflict("You already reported this");
        if (!job.notPaidReportable()) {
            throw conflict("You can report this after you say the work is done, and up to " + JobPost.NOT_PAID_DAYS + " days after the gig is completed");
        }
        Report r = reportRepo.save(Report.builder()
            .reporter(accessService.currentUser()).targetUser(job.getPoster()).job(job).application(a)
            .reason(com.wegotcha.backend.service.ReportService.NOT_PAID)
            .note(com.wegotcha.backend.service.ReportService.noShowNote(req))
            .status(ReportStatus.PENDING).reportedAt(ManilaTime.now()).appealDeadline(ManilaTime.now().plusHours(24))
            .build());
        job.setNotPaidReportedAt(ManilaTime.now());
        jobRepo.save(job);
        chatNotificationService.postReportNotice(r, "Gigster");
        return toDto(a);
    }

    private static boolean ended(Application a) {
        return a.getStatus() == ApplicationStatus.REJECTED || a.getStatus() == ApplicationStatus.CANCELLED;
    }

    private void requireScreeningUnlocked(JobPost job) {
        if (job.getSourceType() != GigSourceType.SERVICE && !Boolean.TRUE.equals(job.getIsScreened())) {
            throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "Unlock screening before reviewing applicants");
        }
    }


}
