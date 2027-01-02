package com.wegotcha.backend.service;

import com.wegotcha.backend.domain.SystemSettings;
import com.wegotcha.backend.repository.SystemSettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SystemSettingsService {
    private final SystemSettingsRepository repo;

    // shortcut: one settings row per process, so a single cached copy is safe; drop the cache if this
    // ever runs on more than one instance and settings must propagate immediately.
    private volatile SystemSettings cached;

    @Transactional
    public SystemSettings getOrCreate() {
        SystemSettings current = cached;
        if (current != null) return current;
        SystemSettings loaded = repo.findFirstByOrderByIdAsc().orElseGet(() ->
            repo.save(SystemSettings.builder().build()));
        cached = loaded;
        return loaded;
    }

    @Transactional
    public SystemSettings update(java.util.function.UnaryOperator<SystemSettings> mutator) {
        SystemSettings settings = getOrCreate();
        SystemSettings updated = mutator.apply(settings);
        try {
            validate(updated);
        } catch (RuntimeException e) {
            cached = null; // mutator already changed the cached entity; reload from DB next read
            throw e;
        }
        SystemSettings saved = repo.save(updated);
        cached = saved;
        return saved;
    }

    public void validate(SystemSettings settings) {
        if (settings.getGcashGigCoinsPerPhp() == null || settings.getGcashGigCoinsPerPhp() < 1
            || settings.getGcashGigCoinsPerPhp() > 1000
            || settings.getNewAccountFreeGigCoins() == null || settings.getNewAccountFreeGigCoins() < 0 || settings.getNewAccountFreeGigCoins() > 1000
            || settings.getStandardGigPostCost() == null || settings.getStandardGigPostCost() < 0 || settings.getStandardGigPostCost() > 100
            || settings.getStandardScreeningUnlockCost() == null || settings.getStandardScreeningUnlockCost() < 0
            || settings.getStandardScreeningUnlockCost() > 1000
            || settings.getMinGigRate() == null || settings.getMinGigRate() < 1 || settings.getMinGigRate() > 1000000) {
            throw new IllegalArgumentException("Invalid GigCoin settings");
        }
    }

    public int getNewAccountFreeGigCoins() { return getOrCreate().getNewAccountFreeGigCoins(); }
    public int getGcashGigCoinsPerPhp() { return getOrCreate().getGcashGigCoinsPerPhp(); }
    public int getStandardGigPostCost() { return getOrCreate().getStandardGigPostCost(); }
    public int getStandardScreeningUnlockCost() { return getOrCreate().getStandardScreeningUnlockCost(); }
    public int getMinGigRate() { return getOrCreate().getMinGigRate(); }
    /** 0 = no limit. 429, not 409: the booking screens read a 409 as "the last room went". Callers lock the client first, so two fast taps cannot both pass. */
    public static void requireFewWaiting(int max, long waiting, String what) {
        if (max > 0 && waiting >= max) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS,
                "You have too many " + what + " waiting for an answer. Wait for a reply or cancel one first.");
        }
    }

    public int getMaxWaitingOrders() { return getOrCreate().getMaxWaitingOrders(); }
    public int getMaxWaitingStays() { return getOrCreate().getMaxWaitingStays(); }
    public int getMaxWaitingBookings() { return getOrCreate().getMaxWaitingBookings(); }
    public int getMaxActiveGigs() { return getOrCreate().getMaxActiveGigs(); }
    public int getGigPhotosPerDay() { return getOrCreate().getGigPhotosPerDay(); }
    public int getProfilePhotosPerDay() { return getOrCreate().getProfilePhotosPerDay(); }
    public int getReviewPhotosPerDay() { return getOrCreate().getReviewPhotosPerDay(); }
    public boolean isMerchantsEnabled() { return Boolean.TRUE.equals(getOrCreate().getMerchantsEnabled()); }
    public boolean isServicesEnabled() { return Boolean.TRUE.equals(getOrCreate().getServicesEnabled()); }
    public boolean isPropertiesEnabled() { return Boolean.TRUE.equals(getOrCreate().getPropertiesEnabled()); }
}
