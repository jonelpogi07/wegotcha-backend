package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.MerchantProduct;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MerchantProductRepository extends JpaRepository<MerchantProduct, Long> {
    long countByMerchantId(Long merchantId);
    List<MerchantProduct> findByMerchantIdOrderBySortOrderAscIdAsc(Long merchantId);
    Optional<MerchantProduct> findByIdAndMerchantId(Long id, Long merchantId);
    long countByInStock(boolean inStock);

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
