package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.MerchantOrder;
import com.wegotcha.backend.domain.MerchantProduct;
import com.wegotcha.backend.domain.OrderItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

public interface MerchantProductRepository extends JpaRepository<MerchantProduct, Long> {
    long countByMerchantId(Long merchantId);
    List<MerchantProduct> findByMerchantIdOrderBySortOrderAscIdAsc(Long merchantId);
    Optional<MerchantProduct> findByIdAndMerchantId(Long id, Long merchantId);
    long countByInStock(boolean inStock);

    /** Product id to picture for everything in these orders, in one lookup. Products without a picture are left out. */
    default Map<Long, String> pictures(Collection<MerchantOrder> orders) {
        List<Long> ids = orders.stream().filter(o -> o.getItems() != null).flatMap(o -> o.getItems().stream())
                .map(OrderItem::getProductId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        return findAllById(ids).stream().filter(p -> p.getImage() != null && !p.getImage().isBlank())
                .collect(Collectors.toMap(MerchantProduct::getId, MerchantProduct::getImage));
    }

    String ADMIN_WHERE = "WHERE (:anyStock = true OR p.inStock = :inStock) AND (:merchantId = -1 OR m.id = :merchantId) "
            + "AND (LOWER(p.name) LIKE :q ESCAPE '!' OR LOWER(m.name) LIKE :q ESCAPE '!')";

    @Query(value = "SELECT p FROM MerchantProduct p JOIN FETCH p.merchant m " + ADMIN_WHERE
            + " ORDER BY p.inStock ASC, LOWER(p.name) ASC, p.id ASC",
            countQuery = "SELECT COUNT(p) FROM MerchantProduct p JOIN p.merchant m " + ADMIN_WHERE)
    Page<MerchantProduct> findForAdmin(@Param("q") String q, @Param("anyStock") boolean anyStock,
                                       @Param("inStock") boolean inStock, @Param("merchantId") long merchantId, Pageable p);

    /** Every filter is optional. {@code search} is part of a product or store name. */
    default Page<MerchantProduct> adminSearch(String search, Boolean inStock, Long merchantId, Pageable p) {
        String q = search == null ? "" : search.trim().toLowerCase(java.util.Locale.ROOT);
        return findForAdmin("%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%",
                inStock == null, Boolean.TRUE.equals(inStock), merchantId == null ? -1 : merchantId, p);
    }
}
