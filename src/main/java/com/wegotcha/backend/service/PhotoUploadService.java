package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.JobPost;
import com.wegotcha.backend.domain.PhotoUpload;
import com.wegotcha.backend.domain.Review;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.PhotoUploadRepository;
import com.wegotcha.backend.repository.ReviewRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gig, profile and review photos: reserve a row under a lock, then upload outside any transaction. Replaced gig and
 * profile photos are deleted, and so are all photos of a deleted account.
 * TransactionTemplate on purpose: an annotation is ignored when a class calls its own method.
 */
@Slf4j
@Service
public class PhotoUploadService {
    /** Only the folders of this class: a shop, ID or chat photo can never match. */
    private static final Pattern OURS = Pattern.compile("/image/upload/(?:v\\d+/)?(gig-marketplace/(gig|profile|review)s/[\\w-]+)\\.\\w+$");

    private final PhotoUploadRepository uploads;
    private final CloudinaryService cloudinary;
    private final SystemSettingsService settings;
    private final UserRepository users;
    private final JobPostRepository jobs;
    private final ReviewRepository reviews;
    private final ApplicationEventPublisher publisher;
    private final TransactionTemplate tx;

    public PhotoUploadService(PhotoUploadRepository uploads, CloudinaryService cloudinary, SystemSettingsService settings,
                              UserRepository users, JobPostRepository jobs, ReviewRepository reviews,
                              ApplicationEventPublisher publisher, PlatformTransactionManager transactions) {
        this.uploads = uploads;
        this.cloudinary = cloudinary;
        this.settings = settings;
        this.users = users;
        this.jobs = jobs;
        this.reviews = reviews;
        this.publisher = publisher;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Returns the photo's link. */
    public String upload(Long userId, PhotoUpload.Kind kind, MultipartFile file) {
        CloudinaryService.readImage(file);
        PhotoUpload row = tx.execute(s -> reserve(userId, kind));
        try {
            String url = cloudinary.uploadAs(file, row.getPublicId());
            row.setUrl(url);
            uploads.save(row);
            return url;
        } catch (RuntimeException e) {
            // A failed try must not use up the limit. The upload may still have arrived, so try to delete it too.
            delete(row.getPublicId()); // first: never throws, and the row delete fails if the database is down
            uploads.deleteById(row.getId());
            throw e;
        }
    }

    private PhotoUpload reserve(Long userId, PhotoUpload.Kind kind) {
        int limit = switch (kind) {
            case GIG -> settings.getGigPhotosPerDay();
            case PROFILE -> settings.getProfilePhotosPerDay();
            case REVIEW -> settings.getReviewPhotosPerDay();
        };
        String name = kind.name().toLowerCase(java.util.Locale.ROOT);
        if (limit > 0) {
            uploads.lockReservations(userId);
            if (uploads.countByUserIdAndKindAndCreatedAtGreaterThanEqual(userId, kind, ManilaTime.today().atStartOfDay()) >= limit) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "You've reached today's limit for " + name + " photos. Please try again tomorrow.");
            }
        }
        return uploads.save(PhotoUpload.builder().userId(userId).kind(kind).createdAt(ManilaTime.now())
                .publicId("gig-marketplace/" + name + "s/" + UUID.randomUUID()).build());
    }

    // After the commit, on another thread. fallbackExecution: the profile save has no surrounding transaction.
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onReplaced(PhotosReplacedEvent e) {
        try {
            String profile = users.findById(e.userId()).map(User::getProfileImage).orElse(null);
            Map<Long, PhotoUpload> candidates = new LinkedHashMap<>();
            if (!e.removed().isEmpty()) {
                uploads.findByUserIdAndUrlInAndDeletedAtIsNull(e.userId(), e.removed()).forEach(p -> candidates.put(p.getId(), p));
            }
            // Profile uploads older than the current one were never saved; newer ones may still be on their way.
            if (e.kind() == PhotoUpload.Kind.PROFILE && profile != null) {
                uploads.findFirstByUserIdAndUrl(e.userId(), profile).ifPresent(current -> uploads
                        .findByUserIdAndKindAndCreatedAtBeforeAndUrlIsNotNullAndDeletedAtIsNull(e.userId(), e.kind(), current.getCreatedAt())
                        .forEach(p -> candidates.put(p.getId(), p)));
            }
            for (PhotoUpload p : candidates.values()) {
                if (p.getKind() == PhotoUpload.Kind.REVIEW || inUse(p.getUrl()) || !delete(p.getPublicId())) continue;
                p.setDeletedAt(ManilaTime.now());
                uploads.save(p);
            }
        } catch (RuntimeException ex) {
            log.warn("Could not clean up replaced photos of user {}", e.userId(), ex);
        }
    }

    /**
     * For a deleted account, inside that transaction: takes the person's photos off their gigs and reviews, and records
     * the ones from before uploads were recorded, so a file that cannot be deleted now is tried again later.
     */
    public void forgetPerson(Long userId, String profileImage) {
        if (profileImage != null) record(userId, profileImage);
        for (JobPost j : jobs.findByPosterId(userId, Pageable.unpaged())) {
            if (j.getImages() == null) continue;
            List<String> rest = new ArrayList<>(j.getImages());
            if (rest.removeIf(url -> url == null || record(userId, url))) j.setImages(rest);
        }
        for (Review r : reviews.findByReviewerId(userId)) {
            if (r.getPhotos() == null) continue;
            List<String> rest = new ArrayList<>(r.getPhotos());
            rest.removeIf(url -> url == null || record(userId, url));
            r.setPhotos(rest.isEmpty() ? null : rest);
        }
        publisher.publishEvent(new AccountPhotosRemovedEvent(userId));
    }

    /** False for a link that is not a gig, profile or review photo. */
    private boolean record(Long userId, String url) {
        Matcher m = OURS.matcher(url);
        if (!m.find()) return false;
        if (!uploads.existsByPublicId(m.group(1))) {
            uploads.save(PhotoUpload.builder().userId(userId).kind(PhotoUpload.Kind.valueOf(m.group(2).toUpperCase(java.util.Locale.ROOT)))
                    .publicId(m.group(1)).url(url).createdAt(ManilaTime.now()).build());
        }
        return true;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAccountPhotosRemoved(AccountPhotosRemovedEvent e) {
        for (PhotoUpload p : uploads.findByUserId(e.userId())) {
            try {
                // A photo someone else still shows stays, and is looked at again with the next sweep.
                if (p.getDeletedAt() == null && (inUse(p.getUrl()) || !delete(p.getPublicId()))) continue;
                uploads.delete(p);
            } catch (RuntimeException ex) {
                log.warn("Could not clean up photo {} of a deleted account, will try again", p.getId(), ex);
            }
        }
    }

    /** Also runs at start, because the free server sleeps. Covers accounts deleted before this existed. */
    @Scheduled(fixedRate = 86_400_000)
    public void sweepDeletedAccounts() {
        for (Long userId : uploads.findDeletedAccountsWithPhotos()) {
            try {
                tx.executeWithoutResult(s -> forgetPerson(userId, null));
            } catch (RuntimeException e) {
                log.warn("Could not clean the photos of deleted account {}, will try again", userId, e);
            }
        }
    }

    private boolean inUse(String url) {
        return url != null && (users.existsByProfileImage(url) || jobs.isImageInUse(url) || reviews.isPhotoInUse(url));
    }

    private boolean delete(String publicId) {
        try {
            cloudinary.deletePhoto(publicId);
            return true;
        } catch (RuntimeException e) {
            log.warn("Could not delete photo {}", publicId, e);
            return false;
        }
    }
}
