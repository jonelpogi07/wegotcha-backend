package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.Merchant;
import com.wegotcha.backend.domain.MerchantCategory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface MerchantRepository extends JpaRepository<Merchant, Long> {
    Optional<Merchant> findByOwnerId(Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Merchant m WHERE m.id = :id")
    Optional<Merchant> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"owner", "products"})
    Optional<Merchant> findWithProductsById(Long id);

    long countByIsOpenTrue();
    long countByIsActiveTrue();
    long countByIsVerifiedFalseAndIsActiveTrue();

    @EntityGraph(attributePaths = "owner")
    @Query(value = "SELECT m FROM Merchant m JOIN m.owner o WHERE " +
            "(:q = '' OR LOWER(m.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.email) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.firstName) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(o.lastName) LIKE LOWER(CONCAT('%', :q, '%'))) " +
            "AND (:verified IS NULL OR m.isVerified = :verified) " +
            "AND (:active IS NULL OR m.isActive = :active)",
            countQuery = "SELECT COUNT(m) FROM Merchant m JOIN m.owner o WHERE " +
                    "(:q = '' OR LOWER(m.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
                    "OR LOWER(o.email) LIKE LOWER(CONCAT('%', :q, '%')) " +
                    "OR LOWER(o.firstName) LIKE LOWER(CONCAT('%', :q, '%')) " +
                    "OR LOWER(o.lastName) LIKE LOWER(CONCAT('%', :q, '%'))) " +
                    "AND (:verified IS NULL OR m.isVerified = :verified) " +
                    "AND (:active IS NULL OR m.isActive = :active)")
    Page<Merchant> adminSearch(@Param("q") String q,
                               @Param("verified") Boolean verified,
                               @Param("active") Boolean active,
                               Pageable pageable);

    @EntityGraph(attributePaths = "owner") // the card shows whether the owner can be paid
    @Query("SELECT m FROM Merchant m WHERE " +
            "m.isVerified = true AND m.isActive = true AND m.owner.role <> com.wegotcha.backend.domain.Role.ADMIN AND " +
            "(:q = '' OR LOWER(m.name) LIKE LOWER(CONCAT('%', :q, '%')) " +
            "OR LOWER(COALESCE(m.tagline, '')) LIKE LOWER(CONCAT('%', :q, '%'))) " +
            "AND (:filterByCategory = false OR " +
            "EXISTS (SELECT mc FROM Merchant m2 JOIN m2.categories mc WHERE m2 = m AND mc IN :categories)) " +
            "AND (:barangay = '' OR LOWER(TRIM(m.barangay)) = LOWER(TRIM(:barangay))) " +
            "AND (:city = '' OR LOWER(TRIM(m.city)) = LOWER(TRIM(:city))) " +
            "AND (:isOpen IS NULL OR m.isOpen = :isOpen) " +
            "AND m.owner.id NOT IN :hiddenOwnerIds")
    Page<Merchant> search(@Param("q") String q,
                          @Param("categories") List<MerchantCategory> categories,
                          @Param("filterByCategory") boolean filterByCategory,
                          @Param("barangay") String barangay,
                          @Param("city") String city,
                          @Param("isOpen") Boolean isOpen,
                          @Param("hiddenOwnerIds") java.util.Collection<Long> hiddenOwnerIds,
                          Pageable pageable);
}
