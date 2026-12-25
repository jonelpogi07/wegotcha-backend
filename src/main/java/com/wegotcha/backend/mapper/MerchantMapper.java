package com.wegotcha.backend.mapper;

import com.wegotcha.backend.common.ManilaTime;
import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import com.wegotcha.backend.domain.MerchantProduct;
import com.wegotcha.backend.dto.MerchantDTO;
import com.wegotcha.backend.dto.MerchantProductDTO;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

public final class MerchantMapper {
    private MerchantMapper() {}

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    /** Public view: no GCash. */
    public static MerchantDTO toDto(Merchant merchant, boolean includeProducts) {
        return toDto(merchant, includeProducts, false);
    }

    /** includePayment is true only for the owner's own view (/merchants/me, create, update). */
    public static MerchantDTO toDto(Merchant merchant, boolean includeProducts, boolean includePayment) {
        List<MerchantProductDTO> products = includeProducts
                ? merchant.getProducts().stream()
                    .sorted(Comparator.comparing(MerchantProduct::getSortOrder, Comparator.nullsLast(Integer::compareTo))
                            .thenComparing(MerchantProduct::getId))
                    .map(MerchantMapper::toProductDto)
                    .toList()
                : List.of();
        List<MerchantCategory> categories = merchant.getCategories() == null
                ? List.of()
                : merchant.getCategories().stream().sorted().toList();
        return MerchantDTO.builder()
                .id(merchant.getId())
                .ownerId(merchant.getOwner().getId())
                .name(merchant.getName())
                .tagline(merchant.getTagline())
                .bannerImage(merchant.getBannerImage())
                .categories(categories)
                .barangay(merchant.getBarangay())
                .city(merchant.getCity())
                .isOpen(merchant.getIsOpen())
                .isVerified(merchant.getIsVerified())
                .isActive(merchant.getIsActive())
                .ratingAverage(merchant.getRatingAverage())
                .ratingCount(merchant.getRatingCount())
                .prepTimeMin(merchant.getPrepTimeMin())
                .prepTimeMax(merchant.getPrepTimeMax())
                .gigPostCost(merchant.getGigPostCost())
                .completionFeePercent(merchant.getCompletionFeePercent())
                .lat(merchant.getLat())
                .lng(merchant.getLng())
                .screeningUnlockCost(0)
                .openTime(merchant.openTimeOrDefault().format(HH_MM))
                .closeTime(merchant.closeTimeOrDefault().format(HH_MM))
                .open24Hours(merchant.open24HoursOrDefault())
                .acceptingOrders(merchant.hasPaymentDetails() && merchant.acceptsOrdersAt(ManilaTime.now().toLocalTime()))
                .canReceivePayment(merchant.hasPaymentDetails())
                .gcashAccountName(includePayment ? merchant.getOwner().getGcashAccountName() : null)
                .gcashNumber(includePayment ? merchant.getOwner().getGcashNumber() : null)
                .gcashQrUrl(includePayment ? merchant.getOwner().getGcashQrUrl() : null)
                .createdAt(merchant.getCreatedAt())
                .updatedAt(merchant.getUpdatedAt())
                .products(products)
                .build();
    }

    public static MerchantProductDTO toProductDto(MerchantProduct product) {
        return MerchantProductDTO.builder()
                .id(product.getId())
                .merchantId(product.getMerchant().getId())
                .name(product.getName())
                .description(product.getDescription())
                .image(product.getImage())
                .price(product.getPrice())
                .inStock(product.getInStock())
                .sortOrder(product.getSortOrder())
                .build();
    }
}
