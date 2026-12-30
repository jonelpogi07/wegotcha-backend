package com.wegotcha.backend.service;

import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.domain.Application;
import com.wegotcha.backend.domain.ApplicationStatus;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.ApplicationRepository;
import com.wegotcha.backend.repository.JobPostRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.FORBIDDEN;

@Service
@RequiredArgsConstructor
public class ApplicationAccessService {
    private final ApplicationRepository appRepo;
    private final JobPostRepository jobRepo;
    private final CurrentUser currentUser;
    private final BusinessStaffService staff;

    public Application getApplicationForApplicant(Long applicationId) {
        User u = currentUser.requireNonAdmin();
        Application a = appRepo.findById(applicationId).orElseThrow();
        if (!a.getApplicant().getId().equals(u.getId())) {
            throw new ResponseStatusException(FORBIDDEN, "Only the applicant can access this application");
        }
        return a;
    }

    public Application getApplicationForApplicantForUpdate(Long applicationId) {
        User u = currentUser.requireNonAdmin();
        Application a = appRepo.findByIdForUpdate(applicationId).orElseThrow();
        if (!a.getApplicant().getId().equals(u.getId())) {
            throw new ResponseStatusException(FORBIDDEN, "Only the applicant can access this application");
        }
        return a;
    }

    /** For answering a request: the applicant, or for a service booking the provider's staff. */
    public Application getRequestToAnswerForUpdate(Long applicationId) {
        User u = currentUser.requireNonAdmin();
        Application a = appRepo.findByIdForUpdate(applicationId).orElseThrow();
        if (!a.getApplicant().getId().equals(u.getId()) && staff.serviceOwner(u, a.getJob()) == null) {
            throw new ResponseStatusException(FORBIDDEN, "Only the applicant can access this application");
        }
        return a;
    }

    /** True when the caller answers for a provider they work for. */
    public boolean isStaffFor(Application a) {
        return !a.getApplicant().getId().equals(currentUser.requireNonAdmin().getId());
    }

    public Application getApplicationForPoster(Long applicationId) {
        return forPoster(appRepo.findById(applicationId).orElseThrow());
    }

    public Application getApplicationForPosterForUpdate(Long applicationId) {
        return forPoster(appRepo.findByIdForUpdate(applicationId).orElseThrow());
    }

    private Application forPoster(Application a) {
        User u = currentUser.requireNonAdmin();
        if (!a.getJob().getPoster().getId().equals(u.getId())) {
            throw new ResponseStatusException(FORBIDDEN, "Only the poster can access this application");
        }
        return a;
    }

    public JobPost getJobForPoster(Long jobId) {
        JobPost job = jobRepo.findById(jobId).orElseThrow();
        User u = currentUser.requireNonAdmin();
        if (!job.getPoster().getId().equals(u.getId())) {
            throw new ResponseStatusException(FORBIDDEN, "Only the poster can access this job");
        }
        return job;
    }

    public boolean isApplicant(Application a) {
        User u = currentUser.getOrNull();
        return u != null && a.getApplicant().getId().equals(u.getId());
    }

    public boolean isPoster(Application a) {
        User u = currentUser.getOrNull();
        return u != null && a.getJob().getPoster().getId().equals(u.getId());
    }

    public boolean isParticipant(Application a) {
        return isApplicant(a) || isPoster(a);
    }

    public boolean canChat(Application a) {
        ApplicationStatus status = a.getStatus();
        // OFFERED stays open so the gigster can ask before confirming.
        return status == ApplicationStatus.SCREENING || status == ApplicationStatus.OFFERED
            || status == ApplicationStatus.ACCEPTED;
    }

    public User currentUser() {
        return currentUser.requireNonAdmin();
    }
}