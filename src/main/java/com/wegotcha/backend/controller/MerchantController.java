package com.wegotcha.backend.controller;

import com.wegotcha.backend.common.UploadUrl;
import com.wegotcha.backend.common.CurrentUser;
import com.wegotcha.backend.common.GeoUtil;
import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.BusinessKind;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.MerchantProduct;
import com.wegotcha.backend.domain.Role;
import com.wegotcha.backend.domain.User;
import com.wegotcha.backend.dto.*;
import com.wegotcha.backend.mapper.MerchantMapper;
import com.wegotcha.backend.repository.MerchantProductRepository;
import com.wegotcha.backend.repository.MerchantRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.wegotcha.backend.service.ListingPlace;
import com.wegotcha.backend.service.SystemSettingsService;

import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;

@RestController
@RequestMapping("/api/v1/merchants")
@RequiredArgsConstructor
public class MerchantController {
    private final MerchantRepository merchantRepo;
    private final MerchantProductRepository productRepo;
    private final CurrentUser currentUser;
    private final SystemSettingsService systemSettingsService;
    private final com.wegotcha.backend.service.BlockService blockService;
    private final com.wegotcha.backend.service.BusinessStaffService staff;
    private final com.wegotcha.backend.service.PartnerRiderService riders;
    private final com.wegotcha.backend.repository.MerchantOrderRepository orderRepo;
    private final org.springframework.context.ApplicationEventPublisher publisher;

    @GetMapping
    public Page<MerchantDTO> search(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<MerchantCategory> categories,
            @RequestParam(required = false) String barangay,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) Boolean isOpen,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean saved) {
        if (!systemSettingsService.isMerchantsEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Merchants feature is disabled");
        }
        boolean filterByCategory = categories != null && !categories.isEmpty();
        List<MerchantCategory> selectedCategories = filterByCategory
                ? categories
                : List.of(MerchantCategory.values());
        User viewer = currentUser.getOrNull();
        return merchantRepo.search(
                clean(q), selectedCategories, filterByCategory, clean(barangay), clean(city), isOpen,
                blockService.hiddenOwnerIds(viewer), com.wegotcha.backend.service.FavoriteService.savedBy(saved, viewer),
                PageRequest.of(page, Math.min(size, 50), com.wegotcha.backend.common.NearSort.byHome(viewer, "m.lat", "m.lng",
                        Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id")))))
            .map(merchant -> MerchantMapper.toDto(merchant, false));
    }

    @GetMapping("/me")
    public MerchantDTO mine() {
        Long ownerId = currentUser.requireNonAdmin().getId();
        return merchantRepo.findWithProductsById(merchantRepo.findByOwnerIdAndClosedAtIsNull(ownerId)
                .map(Merchant::getId).orElse(-1L))
            .map(merchant -> MerchantMapper.toDto(merchant, true, true))
            .orElse(null);
    }

    @GetMapping("/{id}")
    public MerchantDTO get(@PathVariable Long id) {
        Merchant merchant = merchantRepo.findWithProductsById(id).orElseThrow();
        if ((!Boolean.TRUE.equals(merchant.getIsVerified()) || !Boolean.TRUE.equals(merchant.getIsActive())
                || merchant.getOwner().getRole() == Role.ADMIN || CurrentUser.suspended(merchant.getOwner()))
                && !canManageHiddenProfile(merchant.getOwner().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        blockService.hideIfBlocked(currentUser.getOrNull(), merchant.getOwner().getId());
        // The same rule that refuses the order, told before anyone fills a basket.
        return MerchantMapper.toDto(merchant, true).toBuilder()
            .ridersNearby(merchant.getLat() != null && merchant.getLng() != null && riders.hasCoverage(merchant.getLat(), merchant.getLng()))
            .build();
    }

    @PostMapping
    @Transactional
    public MerchantDTO create(@Valid @RequestBody CreateMerchantRequest request) {
        User owner = currentUser.requireNonAdmin();
        CurrentUser.requireIdVerified(owner);
        // One store per owner: a store they closed is opened again, so its reviews and orders stay.
        Merchant merchant = merchantRepo.findByOwnerId(owner.getId()).orElseGet(() -> Merchant.builder().owner(owner).build());
        boolean again = merchant.getClosedAt() != null;
        if (merchant.getId() != null && !again) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a merchant profile");
        }
        requirePrepTimeOrder(request.getPrepTimeMin(), request.getPrepTimeMax());
        requireOpenBeforeClose(parseTime(request.getOpenTime(), LocalTime.of(8, 0)),
                parseTime(request.getCloseTime(), LocalTime.of(21, 0)));
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getBannerImage(), false);
        List<MerchantCategory> categories = request.getCategories();
        merchant.setName(request.getName().trim());
        merchant.setTagline(request.getTagline());
        merchant.setBannerImage(request.getBannerImage());
        merchant.setCategories(new LinkedHashSet<>(categories));
        merchant.setBarangay(request.getBarangay().trim());
        merchant.setCity(request.getCity().trim());
        merchant.setIsOpen(request.getIsOpen() != null ? request.getIsOpen() : true);
        merchant.setPrepTimeMin(request.getPrepTimeMin() != null ? request.getPrepTimeMin() : 15);
        merchant.setPrepTimeMax(request.getPrepTimeMax() != null ? request.getPrepTimeMax() : 20);
        merchant.setLat(request.getLat());
        merchant.setLng(request.getLng());
        merchant.setOpenTime(parseTime(request.getOpenTime(), LocalTime.of(8, 0)));
        merchant.setCloseTime(parseTime(request.getCloseTime(), LocalTime.of(21, 0)));
        merchant.setOpen24Hours(Boolean.TRUE.equals(request.getOpen24Hours()));
        if (again) {
            merchant.setClosedAt(null);
            merchant.setIsActive(true);
            merchant.setIsVerified(false); // an admin looks at it again
            merchant.setUpdatedAt(ManilaTime.now());
            publisher.publishEvent(new com.wegotcha.backend.service.AdminAlerts.Alert(owner.getId(), "New store to review", "wants to open a store.",
                "/admin?tab=merchants", "store-new:" + merchant.getId() + ":" + merchant.getUpdatedAt()));
        }
        merchantRepo.save(merchant);
        return MerchantMapper.toDto(merchant, true, true);
    }

    @PutMapping("/{id}")
    @Transactional
    public MerchantDTO update(@PathVariable Long id, @Valid @RequestBody UpdateMerchantRequest request) {
        Merchant merchant = getOwnedMerchant(id); // 403 before any validation message
        // A side omitted from the request is compared against the stored value.
        requirePrepTimeOrder(
            request.getPrepTimeMin() != null ? request.getPrepTimeMin() : merchant.getPrepTimeMin(),
            request.getPrepTimeMax() != null ? request.getPrepTimeMax() : merchant.getPrepTimeMax());
        // A side omitted from the request keeps the stored time.
        LocalTime openTime = request.getOpenTime() != null
                ? parseTime(request.getOpenTime(), merchant.openTimeOrDefault()) : merchant.openTimeOrDefault();
        LocalTime closeTime = request.getCloseTime() != null
                ? parseTime(request.getCloseTime(), merchant.closeTimeOrDefault()) : merchant.closeTimeOrDefault();
        boolean open24Hours = request.getOpen24Hours() != null
                ? request.getOpen24Hours() : merchant.open24HoursOrDefault();
        if (!open24Hours) requireOpenBeforeClose(openTime, closeTime);
        GeoUtil.requireValidPin(request.getLat(), request.getLng(), false);
        UploadUrl.requireUploadUrl(request.getBannerImage(), false);
        ListingPlace before = place(merchant);
        if (request.getLat() != null) { // omitted pin keeps the existing one
            merchant.setLat(request.getLat());
            merchant.setLng(request.getLng());
        }
        merchant.setName(request.getName().trim());
        merchant.setTagline(request.getTagline());
        merchant.setBannerImage(request.getBannerImage());
        List<MerchantCategory> categories = request.getCategories();
        merchant.setCategories(new LinkedHashSet<>(categories));
        merchant.setBarangay(request.getBarangay().trim());
        merchant.setCity(request.getCity().trim());
        merchant.setIsOpen(request.getIsOpen());
        if (request.getPrepTimeMin() != null) merchant.setPrepTimeMin(request.getPrepTimeMin());
        if (request.getPrepTimeMax() != null) merchant.setPrepTimeMax(request.getPrepTimeMax());
        merchant.setOpenTime(openTime);
        merchant.setCloseTime(closeTime);
        merchant.setOpen24Hours(open24Hours);
        merchant.setUpdatedAt(ManilaTime.now());
        if (Boolean.TRUE.equals(merchant.getIsVerified())) before.tellAdminsOfChange(place(merchant), publisher, merchant.getOwner().getId(), "store", "merchants", id);
        return MerchantMapper.toDto(merchantRepo.save(merchant), true, true);
    }

    private static ListingPlace place(Merchant m) { return new ListingPlace(m.getName(), m.getBarangay(), m.getCity(), m.getLat(), m.getLng()); }

    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        Merchant merchant = getOwnedMerchant(id);
        merchantRepo.findByIdForUpdate(id);
        if (orderRepo.existsByMerchantIdAndStatusIn(id, com.wegotcha.backend.service.AccountDeletionService.ACTIVE_ORDER_STATUSES)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This store still has open orders. Finish or cancel them first");
        }
        staff.forget(BusinessKind.MERCHANT, id);
        if (orderRepo.existsByMerchantId(id)) { // the orders would be erased with it
            merchant.setIsActive(false);
            merchant.setClosedAt(ManilaTime.now());
            merchant.setUpdatedAt(ManilaTime.now());
            merchantRepo.save(merchant);
        } else {
            merchantRepo.delete(merchant);
        }
    }

    @PostMapping("/{id}/products")
    @Transactional
    public MerchantProductDTO addProduct(@PathVariable Long id, @Valid @RequestBody MerchantProductRequest request) {
        Merchant merchant = getOwnedMerchant(id);
        MerchantProduct product = newProduct(merchant, request);
        return MerchantMapper.toProductDto(productRepo.save(product));
    }

    @PutMapping("/{id}/products/{productId}")
    @Transactional
    public MerchantProductDTO updateProduct(@PathVariable Long id, @PathVariable Long productId,
                                             @Valid @RequestBody MerchantProductRequest request) {
        Merchant merchant = getOwnedMerchant(id);
        MerchantProduct product = productRepo.findByIdAndMerchantId(productId, merchant.getId()).orElseThrow();
        UploadUrl.requireUploadUrl(request.getImage(), false);
        product.setName(request.getName().trim());
        product.setDescription(request.getDescription());
        product.setImage(request.getImage());
        product.setPrice(request.getPrice());
        if (request.getInStock() != null) product.setInStock(request.getInStock());
        if (request.getSortOrder() != null) product.setSortOrder(request.getSortOrder());
        product.setUpdatedAt(ManilaTime.now());
        return MerchantMapper.toProductDto(productRepo.save(product));
    }

    @DeleteMapping("/{id}/products/{productId}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteProduct(@PathVariable Long id, @PathVariable Long productId) {
        Merchant merchant = getOwnedMerchant(id);
        productRepo.delete(productRepo.findByIdAndMerchantId(productId, merchant.getId()).orElseThrow());
    }

    @PutMapping("/{id}/products/{productId}/stock")
    @Transactional
    public MerchantProductDTO setStock(@PathVariable Long id, @PathVariable Long productId,
                                        @RequestBody(required = false) java.util.Map<String, Boolean> body) {
        User caller = currentUser.requireNonAdmin();
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        if (staff.actFor(caller, BusinessKind.MERCHANT, id, merchant.getOwner(), false) == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can manage this merchant");
        }
        Boolean inStock = body != null ? body.get("inStock") : null;
        if (inStock == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "inStock is required");
        }
        MerchantProduct product = productRepo.findByIdAndMerchantId(productId, merchant.getId()).orElseThrow();
        product.setInStock(inStock);
        product.setUpdatedAt(ManilaTime.now());
        String name = product.getName() == null ? "" : product.getName();
        staff.log(caller, BusinessKind.MERCHANT, id, merchant.getOwner(),
            "Marked " + name.substring(0, Math.min(name.length(), 120)) + (inStock ? " in stock" : " out of stock"));
        return MerchantMapper.toProductDto(productRepo.save(product));
    }

    private static LocalTime parseTime(String value, LocalTime fallback) {
        return value == null || value.isBlank() ? fallback : LocalTime.parse(value);
    }

    private static void requireOpenBeforeClose(LocalTime openTime, LocalTime closeTime) {
        if (!closeTime.isAfter(openTime)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Closing time must be after opening time");
        }
    }

    private static void requirePrepTimeOrder(Integer min, Integer max) {
        if (min != null && max != null && min > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prep time minimum can't be more than the maximum");
        }
    }

    private Merchant getOwnedMerchant(Long id) {
        Merchant merchant = merchantRepo.findById(id).orElseThrow();
        if (!merchant.getOwner().getId().equals(currentUser.requireNonAdmin().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner can manage this merchant");
        }
        return merchant;
    }

    private boolean canManageHiddenProfile(Long ownerId) {
        User viewer = currentUser.getOrNull();
        return viewer != null && (viewer.getRole() == Role.ADMIN || viewer.getId().equals(ownerId));
    }

    private static MerchantProduct newProduct(Merchant merchant, MerchantProductRequest request) {
        UploadUrl.requireUploadUrl(request.getImage(), false);
        return MerchantProduct.builder()
                .merchant(merchant)
                .name(request.getName().trim())
                .description(request.getDescription())
                .image(request.getImage())
                .price(request.getPrice())
                .inStock(request.getInStock() != null ? request.getInStock() : true)
                .sortOrder(request.getSortOrder() != null ? request.getSortOrder() : 0)
                .build();
    }


    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }
}
