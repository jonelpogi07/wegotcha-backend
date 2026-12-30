package com.wegotcha.backend.service;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.*;
import com.wegotcha.backend.dto.FavoriteDTO;
import com.wegotcha.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Saved gigs, gigsters, stores, services and stays. A place that closed down, is not approved or is blocked drops out of the list and returns when it is back. */
@Service
@RequiredArgsConstructor
public class FavoriteService {
    static final int MAX = 200;

    private final FavoriteRepository favorites;
    private final MerchantRepository merchants;
    private final ServiceProviderRepository providers;
    private final PropertyRepository properties;
    private final JobPostRepository jobs;
    private final UserRepository users;
    private final BlockService blocks;
    private final SystemSettingsService settings;

    @Transactional(readOnly = true)
    public List<FavoriteDTO> list(User me) {
        List<Favorite> saved = favorites.findByUserIdOrderByIdDesc(me.getId());
        Map<SavedKind, Map<Long, FavoriteDTO>> found = new EnumMap<>(SavedKind.class);
        for (SavedKind kind : SavedKind.values()) {
            found.put(kind, visible(me, kind, saved.stream().filter(f -> f.getKind() == kind).map(Favorite::getBusinessId).toList()));
        }
        return saved.stream().map(f -> found.get(f.getKind()).get(f.getBusinessId())).filter(Objects::nonNull).toList();
    }

    @Transactional
    public void save(User me, SavedKind kind, Long id) {
        FavoriteDTO found = visible(me, kind, List.of(id)).get(id);
        if (found == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (!found.open()) throw new ResponseStatusException(HttpStatus.CONFLICT, "This gig is no longer open.");
        if (favorites.countByUserId(me.getId()) >= MAX) throw new ResponseStatusException(HttpStatus.CONFLICT, "You saved " + MAX + " already. Remove one first.");
        favorites.add(me.getId(), kind.name(), id, ManilaTime.now());
    }

    @Transactional
    public void remove(User me, SavedKind kind, Long id) {
        favorites.deleteByUserIdAndKindAndBusinessId(me.getId(), kind, id);
    }

    private Map<Long, FavoriteDTO> visible(User me, SavedKind kind, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Collection<Long> hidden = blocks.hiddenOwnerIds(me);
        return switch (kind) {
            case GIG -> jobs.findWithPosterByIdIn(ids).stream()
                // The title of a direct booking is only for the people in it.
                .filter(j -> j.getVisibility() == null || j.getVisibility() == GigVisibility.PUBLIC)
                .filter(j -> j.getPoster().getRole() != Role.ADMIN && !hidden.contains(j.getPoster().getId()))
                .map(j -> new FavoriteDTO(kind, j.getId(), j.getTitle(), j.getImages() == null || j.getImages().isEmpty() ? null : j.getImages().get(0),
                    null, null, null, j.getAmount(), isOpen(j)))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case GIGSTER -> users.findAllById(ids).stream()
                .filter(u -> !Boolean.FALSE.equals(u.getEnabled()) && u.getRole() != Role.ADMIN && !hidden.contains(u.getId()))
                .map(u -> new FavoriteDTO(kind, u.getId(), name(u), u.getProfileImage(), area(u.getBarangay(), u.getCity()), u.getRatingAverage(), u.getRatingCount(), null, true))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case MERCHANT -> !settings.isMerchantsEnabled() ? Map.of() : merchants.findAllById(ids).stream()
                .filter(m -> shown(m.getIsVerified(), m.getIsActive(), m.getOwner(), hidden))
                .map(m -> new FavoriteDTO(kind, m.getId(), m.getName(), m.getBannerImage(), area(m.getBarangay(), m.getCity()), m.getRatingAverage(), m.getRatingCount(), null, true))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case SERVICE -> !settings.isServicesEnabled() ? Map.of() : providers.findAllById(ids).stream()
                .filter(p -> shown(p.getIsVerified(), p.getIsActive(), p.getOwner(), hidden))
                .map(p -> new FavoriteDTO(kind, p.getId(), p.getName(), p.getThumbnailImage(), area(p.getBarangay(), p.getCity()), p.getRatingAverage(), p.getRatingCount(), null, true))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case PROPERTY -> !settings.isPropertiesEnabled() ? Map.of() : properties.findAllById(ids).stream()
                .filter(p -> shown(p.getIsVerified(), p.getIsActive(), p.getOwner(), hidden))
                .map(p -> new FavoriteDTO(kind, p.getId(), p.getName(), p.getThumbnailImage(), area(p.getBarangay(), p.getCity()), p.getRatingAverage(), p.getRatingCount(), null, true))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
        };
    }

    /** Whose saved items a search is limited to; null for everyone. Logged out, "saved only" finds nothing. */
    public static Long savedBy(boolean saved, User viewer) {
        return !saved ? null : viewer == null ? -1L : viewer.getId();
    }

    /** The same rule as the Gigs tab. */
    private static boolean isOpen(JobPost j) {
        return j.getStatus() == JobStatus.OPEN
            && (j.getTiming() != JobTiming.SCHEDULED || j.getScheduledAt() == null || !j.getScheduledAt().isBefore(ManilaTime.now()));
    }

    private static String name(User u) {
        return Stream.of(u.getFirstName(), u.getLastName()).filter(Objects::nonNull).collect(Collectors.joining(" ")).trim();
    }

    private static boolean shown(Boolean verified, Boolean active, User owner, Collection<Long> hidden) {
        return Boolean.TRUE.equals(verified) && Boolean.TRUE.equals(active) && owner.getRole() != Role.ADMIN && !hidden.contains(owner.getId());
    }

    private static String area(String barangay, String city) {
        return Stream.of(barangay, city).filter(s -> s != null && !s.isBlank()).collect(Collectors.joining(", "));
    }
}
