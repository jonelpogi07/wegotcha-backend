package com.wegotcha.backend.repository;

import com.wegotcha.backend.domain.ServiceCategory;
import com.wegotcha.backend.domain.ServiceProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.Optional;

public interface ServiceProviderRepository extends JpaRepository<ServiceProvider, Long> {
    Optional<ServiceProvider> findByOwnerId(Long ownerId);
    /** Without a service its owner closed. */
    Optional<ServiceProvider> findByOwnerIdAndClosedAtIsNull(Long ownerId);
    boolean existsByIdAndOwnerId(Long id, Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM ServiceProvider p WHERE p.id = :id")
    Optional<ServiceProvider> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"owner", "packages"})
    Optional<ServiceProvider> findWithPackagesById(Long id);

    long countByIsActiveTrue();
    long countByIsVerifiedTrue();
    long countByIsVerifiedFalseAndIsActiveTrue();

    @EntityGraph(attributePaths = "owner")
    @Query(value = "SELECT p FROM ServiceProvider p JOIN p.owner o WHERE " +
            "(:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(o.email)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(o.firstName, ''), ' ', COALESCE(o.lastName, '')))) > 0) " +
            "AND (:verified IS NULL OR p.isVerified = :verified) " +
            "AND (:active IS NULL OR p.isActive = :active)",
            countQuery = "SELECT COUNT(p) FROM ServiceProvider p JOIN p.owner o WHERE " +
                    "(:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
                    "OR LOCATE(LOWER(:q), LOWER(o.email)) > 0 " +
                    "OR LOCATE(LOWER(:q), LOWER(CONCAT(COALESCE(o.firstName, ''), ' ', COALESCE(o.lastName, '')))) > 0) " +
                    "AND (:verified IS NULL OR p.isVerified = :verified) " +
                    "AND (:active IS NULL OR p.isActive = :active)")
    Page<ServiceProvider> adminSearch(@Param("q") String q,
                                      @Param("verified") Boolean verified,
                                      @Param("active") Boolean active,
                                      Pageable pageable);

    @Query("SELECT p FROM ServiceProvider p WHERE " +
            "p.isVerified = true AND p.isActive = true AND p.owner.role <> com.wegotcha.backend.domain.Role.ADMIN AND COALESCE(p.owner.enabled, true) = true AND " +
            "(:q = '' OR LOCATE(LOWER(:q), LOWER(p.name)) > 0 " +
            "OR LOCATE(LOWER(:q), LOWER(COALESCE(p.bio, ''))) > 0) " +
            "AND (:category IS NULL OR p.category = :category) " +
            "AND (:barangay = '' OR LOWER(TRIM(p.barangay)) = LOWER(TRIM(:barangay))) " +
            "AND (:city = '' OR LOWER(TRIM(p.city)) = LOWER(TRIM(:city))) " +
            "AND (:isAvailable IS NULL OR p.isAvailable = :isAvailable) " +
            // Nothing to book yet: the owner sees why on their service page.
            "AND EXISTS (SELECT 1 FROM ServicePackage sp WHERE sp.provider = p AND sp.isActive = true) " +
            "AND p.owner.id NOT IN :hiddenOwnerIds " +
            "AND (:savedBy IS NULL OR p.id IN (SELECT f.businessId FROM Favorite f WHERE f.userId = :savedBy AND f.kind = com.wegotcha.backend.domain.SavedKind.SERVICE))")
    Page<ServiceProvider> search(@Param("q") String q,
                                 @Param("category") ServiceCategory category,
                                 @Param("barangay") String barangay,
                                 @Param("city") String city,
                                 @Param("isAvailable") Boolean isAvailable,
                                 @Param("hiddenOwnerIds") java.util.Collection<Long> hiddenOwnerIds,
                                 @Param("savedBy") Long savedBy,
                                 Pageable pageable);
}
