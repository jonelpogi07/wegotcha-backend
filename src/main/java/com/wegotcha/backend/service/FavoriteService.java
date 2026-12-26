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

/** Saved stores, services and stays. One that closed down, is not approved or is blocked drops out of the list and returns when it is back. */
@Service
@RequiredArgsConstructor
public class FavoriteService {
    static final int MAX = 200;

    private final FavoriteRepository favorites;
    private final MerchantRepository merchants;
    private final ServiceProviderRepository providers;
    private final PropertyRepository properties;
    private final BlockService blocks;
    private final SystemSettingsService settings;

    @Transactional(readOnly = true)
    public List<FavoriteDTO> list(User me) {
        List<Favorite> saved = favorites.findByUserIdOrderByIdDesc(me.getId());
        Map<BusinessKind, Map<Long, FavoriteDTO>> found = new EnumMap<>(BusinessKind.class);
        for (BusinessKind kind : BusinessKind.values()) {
            found.put(kind, visible(me, kind, saved.stream().filter(f -> f.getKind() == kind).map(Favorite::getBusinessId).toList()));
        }
        return saved.stream().map(f -> found.get(f.getKind()).get(f.getBusinessId())).filter(Objects::nonNull).toList();
    }

    @Transactional
    public void save(User me, BusinessKind kind, Long id) {
        if (visible(me, kind, List.of(id)).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (favorites.countByUserId(me.getId()) >= MAX) throw new ResponseStatusException(HttpStatus.CONFLICT, "You saved " + MAX + " places already. Remove one first.");
        favorites.add(me.getId(), kind.name(), id, ManilaTime.now());
    }

    @Transactional
    public void remove(User me, BusinessKind kind, Long id) {
        favorites.deleteByUserIdAndKindAndBusinessId(me.getId(), kind, id);
    }

    private Map<Long, FavoriteDTO> visible(User me, BusinessKind kind, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        Collection<Long> hidden = blocks.hiddenOwnerIds(me);
        return switch (kind) {
            case MERCHANT -> !settings.isMerchantsEnabled() ? Map.of() : merchants.findAllById(ids).stream()
                .filter(m -> shown(m.getIsVerified(), m.getIsActive(), m.getOwner(), hidden))
                .map(m -> new FavoriteDTO(kind, m.getId(), m.getName(), m.getBannerImage(), area(m.getBarangay(), m.getCity()), m.getRatingAverage(), m.getRatingCount()))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case SERVICE -> !settings.isServicesEnabled() ? Map.of() : providers.findAllById(ids).stream()
                .filter(p -> shown(p.getIsVerified(), p.getIsActive(), p.getOwner(), hidden))
                .map(p -> new FavoriteDTO(kind, p.getId(), p.getName(), p.getThumbnailImage(), area(p.getBarangay(), p.getCity()), p.getRatingAverage(), p.getRatingCount()))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
            case PROPERTY -> !settings.isPropertiesEnabled() ? Map.of() : properties.findAllById(ids).stream()
                .filter(p -> shown(p.getIsVerified(), p.getIsActive(), p.getOwner(), hidden))
                .map(p -> new FavoriteDTO(kind, p.getId(), p.getName(), p.getThumbnailImage(), area(p.getBarangay(), p.getCity()), p.getRatingAverage(), p.getRatingCount()))
                .collect(Collectors.toMap(FavoriteDTO::id, f -> f));
        };
    }

    private static boolean shown(Boolean verified, Boolean active, User owner, Collection<Long> hidden) {
        return Boolean.TRUE.equals(verified) && Boolean.TRUE.equals(active) && owner.getRole() != Role.ADMIN && !hidden.contains(owner.getId());
    }

    private static String area(String barangay, String city) {
        return barangay + ", " + city;
    }
}
