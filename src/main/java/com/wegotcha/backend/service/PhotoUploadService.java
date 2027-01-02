package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.PhotoUpload;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.repository.JobPostRepository;
import com.wegotcha.backend.repository.PhotoUploadRepository;
import com.wegotcha.backend.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Gig, profile and review photos: reserve a row under a lock, then upload outside any transaction. Replaced gig and
 * profile photos are deleted.
 * TransactionTemplate on purpose: an annotation is ignored when a class calls its own method.
 */
@Slf4j
@Service
public class PhotoUploadService {
    private final PhotoUploadRepository uploads;
    private final CloudinaryService cloudinary;
    private final SystemSettingsService settings;
    private final UserRepository users;
    private final JobPostRepository jobs;
    private final TransactionTemplate tx;

    public PhotoUploadService(PhotoUploadRepository uploads, CloudinaryService cloudinary, SystemSettingsService settings,
                              UserRepository users, JobPostRepository jobs, PlatformTransactionManager transactions) {
        this.uploads = uploads;
        this.cloudinary = cloudinary;
        this.settings = settings;
        this.users = users;
        this.jobs = jobs;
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
                if (p.getKind() == PhotoUpload.Kind.REVIEW || p.getUrl().equals(profile) || jobs.isImageInUse(p.getUrl()) || !delete(p.getPublicId())) continue;
                p.setDeletedAt(ManilaTime.now());
                uploads.save(p);
            }
        } catch (RuntimeException ex) {
            log.warn("Could not clean up replaced photos of user {}", e.userId(), ex);
        }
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
